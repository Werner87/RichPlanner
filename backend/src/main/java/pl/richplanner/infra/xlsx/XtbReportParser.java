package pl.richplanner.infra.xlsx;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import pl.richplanner.domain.report.OperationClassifier;
import pl.richplanner.domain.report.OperationKind;
import pl.richplanner.domain.report.OpenPositionsSnapshot;
import pl.richplanner.domain.report.ParsedCashOperation;
import pl.richplanner.domain.report.ParsedClosedPosition;
import pl.richplanner.domain.report.ParsedReport;
import pl.richplanner.domain.report.ProductNames;
import pl.richplanner.domain.report.ReportChecks;
import pl.richplanner.domain.report.ReportIssue;
import pl.richplanner.domain.report.TradeCommentParser;
import pl.richplanner.domain.report.TradeDetail;

/**
 * Reads an XTB report with three sheets: Closed Positions, Cash Operations and Open Positions.
 * The layout was derived from real reports: column positions are looked up by header name, units and
 * quirks are documented where they matter. Problems are collected as {@link ReportIssue}s; only a file
 * that is not an XLSX at all raises {@link ReportFormatException}.
 */
public final class XtbReportParser {

    private static final String CASH = "Cash Operations";
    private static final String CLOSED = "Closed Positions";
    private static final String OPEN = "Open Positions";

    private static final List<String> CASH_REQUIRED = List.of("type", "time", "amount", "id", "product");
    private static final List<String> CLOSED_REQUIRED = List.of(
            "instrument", "ticker", "type", "volume", "open price", "open time (utc)", "close price",
            "close time (utc)", "product", "position id", "purchase value", "sale value");
    private static final List<String> OPEN_SUMMARY_REQUIRED = List.of("product", "metric", "amount");
    private static final List<String> OPEN_TABLE_REQUIRED = List.of(
            "product", "instrument/position", "ticker", "volume", "value", "open price", "net profit");

    public ParsedReport parse(String fileName, byte[] content) {
        Map<String, SheetGrid> sheets = new HashMap<>();
        for (SheetGrid grid : GridReader.read(content)) {
            sheets.put(grid.name(), grid);
        }

        List<ReportIssue> issues = new ArrayList<>();
        boolean complete = true;
        for (String required : List.of(CASH, CLOSED, OPEN)) {
            if (!sheets.containsKey(required)) {
                issues.add(ReportIssue.error(required, "Brak arkusza '" + required + "'. To nie jest obsługiwany raport XTB."));
                complete = false;
            }
        }
        if (!complete) {
            return new ParsedReport(fileName, null, null, null, List.of(), null, List.of(), null,
                    new OpenPositionsSnapshot(null, List.of(), List.of(), List.of()), issues);
        }

        SheetGrid cashSheet = sheets.get(CASH);
        SheetGrid closedSheet = sheets.get(CLOSED);
        SheetGrid openSheet = sheets.get(OPEN);

        String account = metaText(cashSheet, "account number");
        if (account == null) {
            issues.add(ReportIssue.error(CASH, "Nie znaleziono numeru konta (Account number)."));
        }
        checkAccountNumber(CLOSED, closedSheet, account, true, issues);
        checkAccountNumber(OPEN, openSheet, account, false, issues);

        Instant dateFrom = metaInstant(cashSheet, "date from (utc)", issues);
        Instant dateTo = metaInstant(cashSheet, "date to (utc)", issues);

        CashResult cash = parseCash(cashSheet, issues);
        ClosedResult closed = parseClosed(closedSheet, issues);
        OpenPositionsSnapshot open = parseOpen(openSheet, issues);

        issues.addAll(ReportChecks.run(cash.operations(), cash.total(), closed.positions(), closed.profitTotal(), open));
        return new ParsedReport(fileName, account, dateFrom, dateTo, cash.operations(), cash.total(),
                closed.positions(), closed.profitTotal(), open, issues);
    }

    // ---- Cash Operations -------------------------------------------------------------------

    private record CashResult(List<ParsedCashOperation> operations, BigDecimal total) {}

    private CashResult parseCash(SheetGrid sheet, List<ReportIssue> issues) {
        Optional<Columns.Header> found = Columns.find(sheet, CASH_REQUIRED);
        if (found.isEmpty()) {
            issues.add(ReportIssue.error(CASH, "Nie znaleziono nagłówka tabeli (kolumny: " + CASH_REQUIRED + ")."));
            return new CashResult(List.of(), null);
        }
        Columns columns = found.get().columns();
        List<ParsedCashOperation> operations = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();
        BigDecimal total = null;

        for (RawRow row : rowsAfter(sheet, found.get().row())) {
            String type = CellValues.text(columns.get(row, "type"));
            if (type == null) {
                continue;
            }
            String location = location(CASH, row);
            try {
                if ("total".equalsIgnoreCase(type)) {
                    total = CellValues.money(columns.get(row, "amount"), "Amount");
                    break;
                }
                Optional<OperationKind> kind = OperationClassifier.classify(type);
                if (kind.isEmpty()) {
                    issues.add(ReportIssue.error(location, "Nieznany typ operacji '" + type
                            + "'. Import wstrzymany: obsługa tego typu musi zostać dodana, żeby nie zafałszować kapitału."));
                    continue;
                }
                ParsedCashOperation operation = cashOperation(columns, row, type, kind.get(), location, issues);
                if (!seenIds.add(operation.xtbId())) {
                    issues.add(ReportIssue.error(location, "Powtórzone ID operacji " + operation.xtbId() + " w pliku."));
                    continue;
                }
                operations.add(operation);
            } catch (CellFormatException e) {
                issues.add(ReportIssue.error(location, e.getMessage()));
            }
        }
        return new CashResult(operations, total);
    }

    private ParsedCashOperation cashOperation(
            Columns columns, RawRow row, String type, OperationKind kind, String location, List<ReportIssue> issues) {
        BigDecimal amount = CellValues.money(columns.get(row, "amount"), "Amount");
        String comment = CellValues.text(columns.get(row, "comment"));
        TradeDetail trade = null;
        if (kind == OperationKind.BUY || kind == OperationKind.SELL) {
            trade = TradeCommentParser.parse(comment).orElse(null);
            if (trade == null) {
                issues.add(ReportIssue.warning(location, "Nie udało się odczytać ilości i ceny z komentarza: " + comment));
            }
        }
        checkSign(kind, amount, location, issues);
        return new ParsedCashOperation(
                CellValues.requiredText(columns.get(row, "id"), "ID"),
                type,
                kind,
                CellValues.instant(columns.get(row, "time"), "Time"),
                amount,
                ProductNames.normalize(CellValues.requiredText(columns.get(row, "product"), "Product")),
                CellValues.text(columns.get(row, "instrument")),
                CellValues.text(columns.get(row, "ticker")),
                CellValues.text(columns.get(row, "category")),
                CellValues.text(columns.get(row, "position id")),
                comment,
                trade);
    }

    private static void checkSign(OperationKind kind, BigDecimal amount, String location, List<ReportIssue> issues) {
        boolean mustBePositive = kind == OperationKind.EXTERNAL_DEPOSIT || kind == OperationKind.SELL;
        boolean mustBeNegative = kind == OperationKind.EXTERNAL_WITHDRAWAL || kind == OperationKind.BUY;
        if ((mustBePositive && amount.signum() <= 0) || (mustBeNegative && amount.signum() >= 0)) {
            issues.add(ReportIssue.error(location, "Nieoczekiwany znak kwoty " + amount + " dla operacji typu " + kind + "."));
        }
    }

    // ---- Closed Positions ------------------------------------------------------------------

    private record ClosedResult(List<ParsedClosedPosition> positions, BigDecimal profitTotal) {}

    private ClosedResult parseClosed(SheetGrid sheet, List<ReportIssue> issues) {
        Optional<Columns.Header> found = Columns.find(sheet, CLOSED_REQUIRED);
        if (found.isEmpty()) {
            issues.add(ReportIssue.error(CLOSED, "Nie znaleziono nagłówka tabeli (kolumny: " + CLOSED_REQUIRED + ")."));
            return new ClosedResult(List.of(), null);
        }
        Columns columns = found.get().columns();
        List<ParsedClosedPosition> positions = new ArrayList<>();
        BigDecimal profitTotal = null;

        for (RawRow row : rowsAfter(sheet, found.get().row())) {
            String instrument = CellValues.text(columns.get(row, "instrument"));
            if (instrument == null) {
                continue;
            }
            String location = location(CLOSED, row);
            try {
                if ("profit/loss".equalsIgnoreCase(instrument)) {
                    profitTotal = CellValues.optionalMoney(columns.get(row, "profit/loss"), "Profit/Loss");
                    break;
                }
                BigDecimal commission = CellValues.optionalMoney(columns.get(row, "commission"), "Commission");
                positions.add(new ParsedClosedPosition(
                        CellValues.requiredText(columns.get(row, "position id"), "Position ID"),
                        ProductNames.normalize(CellValues.requiredText(columns.get(row, "product"), "Product")),
                        instrument,
                        CellValues.requiredText(columns.get(row, "ticker"), "Ticker"),
                        CellValues.text(columns.get(row, "category")),
                        CellValues.requiredText(columns.get(row, "type"), "Type"),
                        CellValues.decimal(columns.get(row, "volume"), "Volume"),
                        CellValues.decimal(columns.get(row, "open price"), "Open Price"),
                        CellValues.instant(columns.get(row, "open time (utc)"), "Open Time"),
                        CellValues.decimal(columns.get(row, "close price"), "Close Price"),
                        CellValues.instant(columns.get(row, "close time (utc)"), "Close Time"),
                        CellValues.money(columns.get(row, "purchase value"), "Purchase Value"),
                        CellValues.money(columns.get(row, "sale value"), "Sale Value"),
                        CellValues.money(columns.get(row, "profit/loss"), "Profit/Loss"),
                        commission == null ? BigDecimal.ZERO.setScale(2) : commission,
                        CellValues.optionalDecimal(columns.get(row, "open conversion rate"), "Open Conversion Rate"),
                        CellValues.optionalDecimal(columns.get(row, "close conversion rate"), "Close Conversion Rate")));
            } catch (CellFormatException e) {
                issues.add(ReportIssue.error(location, e.getMessage()));
            }
        }
        return new ClosedResult(positions, profitTotal);
    }

    // ---- Open Positions --------------------------------------------------------------------

    private OpenPositionsSnapshot parseOpen(SheetGrid sheet, List<ReportIssue> issues) {
        Instant asOf = metaInstant(sheet, "data as of report generated", issues);
        Optional<Columns.Header> table = Columns.find(sheet, OPEN_TABLE_REQUIRED);
        if (table.isEmpty()) {
            issues.add(ReportIssue.error(OPEN, "Nie znaleziono nagłówka tabeli pozycji (kolumny: " + OPEN_TABLE_REQUIRED + ")."));
            return new OpenPositionsSnapshot(asOf, List.of(), List.of(), List.of());
        }

        List<OpenPositionsSnapshot.ProductMetric> summary = new ArrayList<>();
        Optional<Columns.Header> summaryHeader = Columns.find(sheet, OPEN_SUMMARY_REQUIRED);
        if (summaryHeader.isPresent()) {
            summary = parseSummary(sheet, summaryHeader.get(), table.get().row().number(), issues);
        } else {
            issues.add(ReportIssue.warning(OPEN, "Nie znaleziono podsumowania produktów (Product/Metric/Amount)."));
        }

        Columns columns = table.get().columns();
        List<OpenPositionsSnapshot.InstrumentAggregate> aggregates = new ArrayList<>();
        List<OpenPositionsSnapshot.OpenPosition> positions = new ArrayList<>();
        for (RawRow row : rowsAfter(sheet, table.get().row())) {
            String product = CellValues.text(columns.get(row, "product"));
            if (product == null) {
                break;
            }
            String location = location(OPEN, row);
            try {
                String normalizedProduct = ProductNames.normalize(product);
                String side = CellValues.text(columns.get(row, "type"));
                String ticker = CellValues.requiredText(columns.get(row, "ticker"), "Ticker");
                String nameOrId = CellValues.requiredText(columns.get(row, "instrument/position"), "Instrument/Position");
                if (side == null) {
                    aggregates.add(new OpenPositionsSnapshot.InstrumentAggregate(
                            normalizedProduct,
                            nameOrId,
                            ticker,
                            CellValues.text(columns.get(row, "category")),
                            CellValues.decimal(columns.get(row, "volume"), "Volume"),
                            CellValues.money(columns.get(row, "value"), "Value"),
                            CellValues.decimal(columns.get(row, "open price"), "Open price"),
                            CellValues.money(columns.get(row, "net profit"), "Net Profit")));
                } else {
                    positions.add(new OpenPositionsSnapshot.OpenPosition(
                            normalizedProduct,
                            nameOrId,
                            ticker,
                            side,
                            CellValues.decimal(columns.get(row, "volume"), "Volume"),
                            CellValues.money(columns.get(row, "value"), "Value"),
                            CellValues.optionalDecimal(columns.get(row, "current price"), "Current price"),
                            CellValues.decimal(columns.get(row, "open price"), "Open price"),
                            CellValues.instant(columns.get(row, "open time (utc)"), "Open time"),
                            CellValues.money(columns.get(row, "net profit"), "Net Profit")));
                }
            } catch (CellFormatException e) {
                issues.add(ReportIssue.error(location, e.getMessage()));
            }
        }
        return new OpenPositionsSnapshot(asOf, summary, aggregates, positions);
    }

    private List<OpenPositionsSnapshot.ProductMetric> parseSummary(
            SheetGrid sheet, Columns.Header header, int tableHeaderRow, List<ReportIssue> issues) {
        Columns columns = header.columns();
        List<OpenPositionsSnapshot.ProductMetric> metrics = new ArrayList<>();
        for (RawRow row : rowsAfter(sheet, header.row())) {
            String product = CellValues.text(columns.get(row, "product"));
            if (product == null || "note".equalsIgnoreCase(product) || row.number() >= tableHeaderRow) {
                break;
            }
            try {
                metrics.add(new OpenPositionsSnapshot.ProductMetric(
                        ProductNames.normalize(product),
                        CellValues.requiredText(columns.get(row, "metric"), "Metric"),
                        CellValues.money(columns.get(row, "amount"), "Amount"),
                        CellValues.text(columns.get(row, "currency"))));
            } catch (CellFormatException e) {
                issues.add(ReportIssue.error(location(OPEN, row), e.getMessage()));
            }
        }
        return metrics;
    }

    // ---- Shared helpers --------------------------------------------------------------------

    /**
     * The Open Positions sheet of the IKE report carries the main account's number instead of its own.
     * That is a known quirk of the report, so for that sheet a mismatch is only a warning.
     */
    private static void checkAccountNumber(
            String sheetName, SheetGrid sheet, String expected, boolean strict, List<ReportIssue> issues) {
        String found = metaText(sheet, "account number");
        if (expected == null || found == null || found.equals(expected)) {
            return;
        }
        String message = "Numer konta w arkuszu (" + found + ") różni się od numeru w Cash Operations (" + expected + ").";
        if (strict) {
            issues.add(ReportIssue.error(sheetName, message));
        } else {
            // XTB writes the main account's number into the Open Positions sheet of IKE reports. Data is
            // attributed to the account in Cash Operations, so this is informational only.
            issues.add(ReportIssue.warning(sheetName, message
                    + " To znany błąd w raportach XTB dla IKE. Dane przypisano do konta z Cash Operations, "
                    + "więc import jest bezpieczny."));
        }
    }

    private static List<RawRow> rowsAfter(SheetGrid sheet, RawRow header) {
        return sheet.rows().stream().filter(row -> row.number() > header.number()).toList();
    }

    private static String location(String sheet, RawRow row) {
        return sheet + ", wiersz " + row.number();
    }

    /** Value next to a label in the metadata block at the top of a sheet (label in column A, value in B). */
    private static Object metaValue(SheetGrid sheet, String label) {
        int scanned = 0;
        for (RawRow row : sheet.rows()) {
            if (scanned++ >= 15) {
                break;
            }
            String text = CellValues.text(row.cell(0));
            if (text != null && text.strip().toLowerCase(Locale.ROOT).equals(label)) {
                return row.cell(1);
            }
        }
        return null;
    }

    private static String metaText(SheetGrid sheet, String label) {
        return CellValues.text(metaValue(sheet, label));
    }

    private static Instant metaInstant(SheetGrid sheet, String label, List<ReportIssue> issues) {
        Object value = metaValue(sheet, label);
        if (value == null) {
            issues.add(ReportIssue.warning(sheet.name(), "Brak pola '" + label + "'."));
            return null;
        }
        try {
            return CellValues.instant(value, label);
        } catch (CellFormatException e) {
            issues.add(ReportIssue.warning(sheet.name(), e.getMessage()));
            return null;
        }
    }
}
