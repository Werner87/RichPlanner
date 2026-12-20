package pl.richplanner.app;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import pl.richplanner.domain.portfolio.Account;
import pl.richplanner.domain.portfolio.FxRate;
import pl.richplanner.domain.portfolio.ImportStatus;
import pl.richplanner.domain.portfolio.Instrument;
import pl.richplanner.domain.portfolio.InstrumentCurrencies;
import pl.richplanner.domain.portfolio.Product;
import pl.richplanner.domain.report.OpenPositionsSnapshot;
import pl.richplanner.domain.report.ParsedCashOperation;
import pl.richplanner.domain.report.ParsedClosedPosition;
import pl.richplanner.domain.report.ParsedReport;
import pl.richplanner.domain.report.ReportIssue;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.repo.AccountRepository;
import pl.richplanner.infra.repo.CashOperationRepository;
import pl.richplanner.infra.repo.FxRateRepository;
import pl.richplanner.infra.repo.ImportBatchRepository;
import pl.richplanner.infra.repo.InstrumentRepository;
import pl.richplanner.infra.repo.PositionRepository;
import pl.richplanner.infra.xlsx.ReportFiles;
import pl.richplanner.infra.xlsx.ReportFormatException;
import pl.richplanner.infra.xlsx.XtbReportParser;

/**
 * Imports XTB reports in two steps: {@link #preview} computes what would happen without changing
 * anything, {@link #commit} applies it in a single transaction. A failure leaves the portfolio untouched.
 *
 * <p>Re-importing is safe: a completed file (by SHA-256) is refused, and operations already stored
 * (by account and XTB operation ID) are skipped, so overlapping reports never duplicate anything.
 * An operation whose stored amount or time differs from the report is treated as a conflict and refused.
 */
public final class ImportService {

    private final Database database;
    private final XtbReportParser parser;
    private final Clock clock;

    private final AccountRepository accounts = new AccountRepository();
    private final InstrumentRepository instruments = new InstrumentRepository();
    private final ImportBatchRepository batches = new ImportBatchRepository();
    private final CashOperationRepository cashOperations = new CashOperationRepository();
    private final PositionRepository positions = new PositionRepository();
    private final FxRateRepository fxRates = new FxRateRepository();

    public ImportService(Database database, XtbReportParser parser, Clock clock) {
        this.database = database;
        this.parser = parser;
        this.clock = clock;
    }

    /** Every import attempt, newest first, including failed ones. */
    public List<ImportHistoryEntry> history() {
        return database.withConnection(connection -> {
            Map<Long, String> names = new HashMap<>();
            accounts.findAll(connection).forEach(account -> names.put(account.id(), account.name()));
            return batches.findAll(connection).stream()
                    .map(batch -> new ImportHistoryEntry(batch, names.getOrDefault(batch.accountId(), "?")))
                    .toList();
        });
    }

    // ---- Preview ---------------------------------------------------------------------------

    /** Previews every report in an .xlsx file or a .zip of reports. */
    public List<FilePreview> preview(Path path) throws IOException {
        List<FilePreview> previews = new ArrayList<>();
        for (ReportFiles.ReportFile file : ReportFiles.load(path)) {
            previews.add(preview(file));
        }
        return previews;
    }

    public FilePreview preview(ReportFiles.ReportFile file) {
        ParsedReport report;
        try {
            report = parser.parse(file.name(), file.content());
        } catch (ReportFormatException e) {
            report = unreadable(file.name(), e.getMessage());
        }
        ParsedReport parsed = report;
        return database.withConnection(connection -> buildPreview(connection, file, parsed));
    }

    private FilePreview buildPreview(Connection connection, ReportFiles.ReportFile file, ParsedReport report) {
        List<ReportIssue> issues = new ArrayList<>(report.issues());
        boolean alreadyImported = batches.existsCompleted(connection, file.sha256());
        if (alreadyImported) {
            issues.add(ReportIssue.error(file.name(), "Ten plik został już zaimportowany."));
        }

        Optional<Account> account = report.accountNumber() == null
                ? Optional.empty()
                : accounts.findByXtbNumber(connection, report.accountNumber());
        int newOperations = 0;
        int duplicates = 0;
        for (ParsedCashOperation operation : report.cashOperations()) {
            Optional<CashOperationRepository.Stored> stored = account.isEmpty()
                    ? Optional.empty()
                    : cashOperations.find(connection, account.get().id(), operation.xtbId());
            if (stored.isEmpty()) {
                newOperations++;
                continue;
            }
            duplicates++;
            if (conflicts(stored.get(), operation)) {
                issues.add(ReportIssue.error("Cash Operations, ID " + operation.xtbId(),
                        "Operacja jest już zapisana z inną kwotą lub czasem. Import wstrzymany."));
            }
        }

        for (InstrumentChoice choice : instrumentChoices(connection, report)) {
            if (!choice.existing() && !choice.guessed()) {
                issues.add(ReportIssue.warning("Instrument " + choice.ticker(),
                        "Nie rozpoznano waluty po końcówce tickera, wstawiono PLN. Wybierz właściwą walutę "
                                + "instrumentu przed importem."));
            }
        }

        return new FilePreview(file.name(), file.sha256(), label(file.name()), report, alreadyImported,
                account.isPresent(), newOperations, duplicates, issues);
    }

    /** The instruments a preview contains and the currency each would get, so the user can correct them. */
    public List<InstrumentChoice> instrumentChoices(FilePreview preview) {
        return database.withConnection(connection -> instrumentChoices(connection, preview.report()));
    }

    private List<InstrumentChoice> instrumentChoices(Connection connection, ParsedReport report) {
        List<InstrumentChoice> choices = new ArrayList<>();
        for (Map.Entry<String, InstrumentInfo> entry : collectInstruments(report).entrySet()) {
            String ticker = entry.getKey();
            InstrumentInfo info = entry.getValue();
            Optional<Instrument> stored = instruments.findByTicker(connection, ticker);
            if (stored.isPresent()) {
                choices.add(new InstrumentChoice(ticker, stored.get().name(), stored.get().currency(), true, true));
                continue;
            }
            Optional<String> guess = InstrumentCurrencies.guess(ticker, info.category());
            choices.add(new InstrumentChoice(ticker, info.name(), guess.orElse(ImportOptions.ACCOUNT_CURRENCY),
                    false, guess.isPresent()));
        }
        return choices;
    }

    // ---- Commit ----------------------------------------------------------------------------

    /**
     * Applies a previewed report. Everything happens in one transaction; if anything fails nothing is
     * saved. A failed attempt on a known account is additionally recorded in the import history.
     *
     * @throws ImportRejectedException if the preview has errors or the file was imported meanwhile
     */
    public ImportResult commit(FilePreview preview, ImportOptions options) {
        if (!preview.canImport()) {
            String reason = preview.issues().stream()
                    .filter(issue -> issue.severity() == ReportIssue.Severity.ERROR)
                    .map(ReportIssue::message)
                    .findFirst()
                    .orElse("nieznany błąd");
            throw new ImportRejectedException("Import zablokowany: " + reason);
        }
        try {
            return database.inTransaction(connection -> doImport(connection, preview, options));
        } catch (RuntimeException e) {
            if (!(e instanceof ImportRejectedException)) {
                recordFailure(preview, e);
            }
            throw e;
        }
    }

    private ImportResult doImport(Connection connection, FilePreview preview, ImportOptions options) {
        ParsedReport report = preview.report();
        if (batches.existsCompleted(connection, preview.sha256())) {
            throw new ImportRejectedException("Ten plik został już zaimportowany.");
        }

        Account account = accounts.findByXtbNumber(connection, report.accountNumber()).orElse(null);
        if (account == null) {
            account = accounts.insert(connection, report.accountNumber(), options.accountName(), options.accountType());
        }
        long accountId = account.id();

        Map<String, Long> productIds = ensureProducts(connection, accountId, report, options);
        Instant asOf = batchAsOf(report);
        long batchId = batches.insert(connection, accountId, preview.fileName(), preview.sha256(),
                preview.reportLabel(), asOf, clock.instant(), ImportStatus.COMPLETED, null);
        Map<String, InstrumentRef> instrumentRefs = ensureInstruments(connection, report, options);

        int added = 0;
        int skipped = 0;
        for (ParsedCashOperation operation : report.cashOperations()) {
            Optional<CashOperationRepository.Stored> stored = cashOperations.find(connection, accountId, operation.xtbId());
            if (stored.isPresent()) {
                if (conflicts(stored.get(), operation)) {
                    throw new ImportRejectedException("Operacja " + operation.xtbId()
                            + " jest już zapisana z inną kwotą lub czasem.");
                }
                skipped++;
                continue;
            }
            Long instrumentId = operation.ticker() == null ? null : instrumentRefs.get(operation.ticker()).id();
            cashOperations.insert(connection, accountId, productIds.get(operation.product()), instrumentId, operation, batchId);
            added++;
        }

        Map<String, Long> lotIds = new HashMap<>();
        for (LotAssembler.LotData lot : LotAssembler.assemble(report)) {
            long lotId = positions.upsertLot(connection, accountId, productIds.get(lot.product()), lot.positionId(),
                    instrumentRefs.get(lot.ticker()).id(), lot.openedAt(), lot.totalVolume(), lot.openPrice(),
                    lot.closedVolume(), batchId);
            lotIds.put(lot.positionId(), lotId);
        }

        int snapshots = 0;
        Map<String, OpenPositionsSnapshot.OpenPosition> largestByCurrency = new LinkedHashMap<>();
        for (OpenPositionsSnapshot.OpenPosition position : report.openPositions().positions()) {
            positions.insertSnapshot(connection, batchId, lotIds.get(position.positionId()), asOf, position.volume(),
                    position.value(), position.currentPrice(), impliedRate(position), position.netProfit());
            snapshots++;
            String currency = instrumentRefs.get(position.ticker()).currency();
            if (isForeign(currency) && impliedRate(position) != null) {
                largestByCurrency.merge(currency, position,
                        (a, b) -> b.value().compareTo(a.value()) > 0 ? b : a);
            }
        }
        if (report.cashTotal() != null) {
            positions.insertCashSnapshot(connection, batchId, accountId, asOf, report.cashTotal());
        }

        saveFxRates(connection, report, instrumentRefs, largestByCurrency, asOf);

        List<ReportIssue> warnings = preview.issues().stream()
                .filter(issue -> issue.severity() == ReportIssue.Severity.WARNING)
                .toList();
        return new ImportResult(batchId, added, skipped, lotIds.size(), snapshots, warnings);
    }

    private Map<String, Long> ensureProducts(
            Connection connection, long accountId, ParsedReport report, ImportOptions options) {
        Map<String, Long> ids = new HashMap<>();
        for (String name : productNames(report)) {
            Product product = accounts.findProduct(connection, accountId, name)
                    .orElseGet(() -> accounts.insertProduct(connection, accountId, name, ImportOptions.ACCOUNT_CURRENCY));
            ids.put(name, product.id());
        }
        return ids;
    }

    /** Every product (sub-account) that a report mentions, in order of first appearance. */
    static Set<String> productNames(ParsedReport report) {
        Set<String> names = new LinkedHashSet<>();
        report.cashOperations().forEach(op -> names.add(op.product()));
        report.closedPositions().forEach(position -> names.add(position.product()));
        report.openPositions().summary().forEach(metric -> names.add(metric.product()));
        report.openPositions().aggregates().forEach(aggregate -> names.add(aggregate.product()));
        report.openPositions().positions().forEach(position -> names.add(position.product()));
        return names;
    }

    private record InstrumentRef(long id, String currency) {}

    private Map<String, InstrumentRef> ensureInstruments(Connection connection, ParsedReport report, ImportOptions options) {
        Map<String, InstrumentRef> refs = new HashMap<>();
        for (Map.Entry<String, InstrumentInfo> entry : collectInstruments(report).entrySet()) {
            String ticker = entry.getKey();
            InstrumentInfo info = entry.getValue();
            Optional<Instrument> existing = instruments.findByTicker(connection, ticker);
            if (existing.isPresent()) {
                refs.put(ticker, new InstrumentRef(existing.get().id(), existing.get().currency()));
                continue;
            }
            String currency = options.currencyOverride(ticker)
                    .or(() -> InstrumentCurrencies.guess(ticker, info.category()))
                    .orElse(ImportOptions.ACCOUNT_CURRENCY);
            Instrument created = instruments.insert(connection, ticker, info.name(), info.category(), null, currency);
            refs.put(ticker, new InstrumentRef(created.id(), currency));
        }
        return refs;
    }

    private void saveFxRates(
            Connection connection,
            ParsedReport report,
            Map<String, InstrumentRef> instrumentRefs,
            Map<String, OpenPositionsSnapshot.OpenPosition> largestByCurrency,
            Instant asOf) {
        for (Map.Entry<String, OpenPositionsSnapshot.OpenPosition> entry : largestByCurrency.entrySet()) {
            fxRates.save(connection, new FxRate(entry.getKey() + "PLN", date(asOf), impliedRate(entry.getValue()), "IMPLIED"));
        }
        for (ParsedClosedPosition closed : report.closedPositions()) {
            String currency = instrumentRefs.get(closed.ticker()).currency();
            if (!isForeign(currency)) {
                continue;
            }
            if (closed.openConversionRate() != null) {
                fxRates.save(connection, new FxRate(currency + "PLN", date(closed.openTime()), closed.openConversionRate(), "REPORT"));
            }
            if (closed.closeConversionRate() != null) {
                fxRates.save(connection, new FxRate(currency + "PLN", date(closed.closeTime()), closed.closeConversionRate(), "REPORT"));
            }
        }
    }

    private void recordFailure(FilePreview preview, RuntimeException failure) {
        try {
            database.runInTransaction(connection -> {
                Optional<Account> account = accounts.findByXtbNumber(connection, preview.report().accountNumber());
                if (account.isPresent()) {
                    batches.insert(connection, account.get().id(), preview.fileName(), preview.sha256(),
                            preview.reportLabel(), batchAsOf(preview.report()), clock.instant(), ImportStatus.FAILED,
                            failure.getMessage());
                }
            });
        } catch (RuntimeException ignored) {
            // the original failure is what the caller needs to see
        }
    }

    // ---- Helpers ---------------------------------------------------------------------------

    private record InstrumentInfo(String name, String category, String product) {}

    /** Every instrument seen in the report; the first occurrence with a real name wins. */
    private static Map<String, InstrumentInfo> collectInstruments(ParsedReport report) {
        Map<String, InstrumentInfo> found = new LinkedHashMap<>();
        for (ParsedCashOperation op : report.cashOperations()) {
            if (op.ticker() != null) {
                found.putIfAbsent(op.ticker(),
                        new InstrumentInfo(op.instrumentName() != null ? op.instrumentName() : op.ticker(),
                                op.category(), op.product()));
            }
        }
        for (ParsedClosedPosition closed : report.closedPositions()) {
            found.putIfAbsent(closed.ticker(), new InstrumentInfo(closed.instrumentName(), closed.category(), closed.product()));
        }
        for (OpenPositionsSnapshot.InstrumentAggregate aggregate : report.openPositions().aggregates()) {
            found.putIfAbsent(aggregate.ticker(),
                    new InstrumentInfo(aggregate.instrumentName(), aggregate.category(), aggregate.product()));
        }
        for (OpenPositionsSnapshot.OpenPosition position : report.openPositions().positions()) {
            found.putIfAbsent(position.ticker(), new InstrumentInfo(position.ticker(), null, position.product()));
        }
        return found;
    }

    /** PLN per unit of the instrument's currency, implied by the report's own valuation. */
    private static BigDecimal impliedRate(OpenPositionsSnapshot.OpenPosition position) {
        BigDecimal price = position.currentPrice();
        if (price == null || price.signum() <= 0 || position.volume().signum() <= 0) {
            return null;
        }
        return position.value().divide(position.volume().multiply(price), 6, java.math.RoundingMode.HALF_UP);
    }

    private static boolean isForeign(String currency) {
        return currency != null && !"PLN".equals(currency);
    }

    private static boolean conflicts(CashOperationRepository.Stored stored, ParsedCashOperation operation) {
        return stored.amount().compareTo(operation.amount()) != 0 || !stored.occurredAt().equals(operation.time());
    }

    private Instant batchAsOf(ParsedReport report) {
        if (report.openPositions().asOf() != null) {
            return report.openPositions().asOf();
        }
        return report.dateTo() != null ? report.dateTo() : clock.instant();
    }

    private static LocalDate date(Instant instant) {
        return instant.atZone(ZoneOffset.UTC).toLocalDate();
    }

    /** The part of the file name before the first underscore ("PLN_5330..." gives "PLN"). */
    private static String label(String fileName) {
        int underscore = fileName.indexOf('_');
        return underscore > 0 ? fileName.substring(0, underscore) : "XTB";
    }

    private static ParsedReport unreadable(String fileName, String message) {
        return new ParsedReport(fileName, null, null, null, List.of(), null, List.of(), null,
                new OpenPositionsSnapshot(null, List.of(), List.of(), List.of()),
                List.of(ReportIssue.error(fileName, message)));
    }
}
