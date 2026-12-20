package pl.richplanner.infra.xlsx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.richplanner.domain.report.OperationKind;
import pl.richplanner.domain.report.ParsedCashOperation;
import pl.richplanner.domain.report.ParsedReport;
import pl.richplanner.domain.report.ReportIssue;

class XtbReportParserTest {

    private final XtbReportParser parser = new XtbReportParser();

    private static long count(ParsedReport report, OperationKind kind) {
        return report.cashOperations().stream().filter(op -> op.kind() == kind).count();
    }

    @Test
    void convertsExcelSerialDatesToUtcInstants() {
        assertEquals(Instant.EPOCH, ExcelDates.toInstant(25569.0));
        assertEquals(Instant.parse("2026-12-20T00:00:00Z"), ExcelDates.toInstant(46376.0));
        assertEquals(Instant.parse("2026-12-20T12:00:00Z"), ExcelDates.toInstant(46376.5));
    }

    @Test
    void parsesMainAccountReport() {
        ParsedReport report = parser.parse("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18));

        assertTrue(report.issues().isEmpty(), report.issues().toString());
        assertEquals("10000001", report.accountNumber());
        assertEquals(Instant.parse("2006-01-01T00:00:00Z"), report.dateFrom());
        assertEquals(8, report.cashOperations().size());
        assertEquals(new BigDecimal("50.18"), report.cashTotal());

        assertEquals(1, count(report, OperationKind.EXTERNAL_DEPOSIT));
        assertEquals(1, count(report, OperationKind.EXTERNAL_WITHDRAWAL));
        assertEquals(3, count(report, OperationKind.INTERNAL_TRANSFER));
        assertEquals(1, count(report, OperationKind.BUY));
        assertEquals(1, count(report, OperationKind.INTEREST));
        assertEquals(1, count(report, OperationKind.TAX));
    }

    @Test
    void paidInCapitalCountsOnlyExternalDepositsAndWithdrawals() {
        ParsedReport report = parser.parse("PLN.xlsx", ReportFixtures.plnReport("Deposit", 50.18));

        BigDecimal capital = report.cashOperations().stream()
                .filter(op -> op.kind() == OperationKind.EXTERNAL_DEPOSIT
                        || op.kind() == OperationKind.EXTERNAL_WITHDRAWAL)
                .map(ParsedCashOperation::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        assertEquals(0, new BigDecimal("1450.00").compareTo(capital));
    }

    @Test
    void readsPurchaseDetailsAndNormalizesProductNames() {
        ParsedReport report = parser.parse("PLN.xlsx", ReportFixtures.plnReport("Deposit", 50.18));

        ParsedCashOperation purchase = report.cashOperations().stream()
                .filter(op -> op.kind() == OperationKind.BUY).findFirst().orElseThrow();
        assertEquals("Investment Plans", purchase.product());
        assertEquals("1000000002", purchase.positionId());
        assertEquals("1005", purchase.xtbId());
        assertNull(purchase.trade().ticker());
        assertEquals(new BigDecimal("3.5"), purchase.trade().totalVolume());

        var open = report.openPositions();
        assertEquals(Instant.parse("2026-12-20T12:43:35Z"), open.asOf());
        assertEquals(4, open.summary().size());
        assertEquals(1, open.aggregates().size());
        assertEquals(1, open.positions().size());
        assertEquals("Investment Plans", open.positions().get(0).product());
        assertEquals("1000000003", open.positions().get(0).positionId());
        assertEquals(new BigDecimal("1200.00"), open.aggregates().get(0).value());
    }

    @Test
    void readsClosedPositions() {
        ParsedReport report = parser.parse("PLN.xlsx", ReportFixtures.plnReport("Deposit", 50.18));

        assertEquals(1, report.closedPositions().size());
        var closed = report.closedPositions().get(0);
        assertEquals("1000000001", closed.positionId());
        assertEquals("ISAC.UK", closed.ticker());
        assertEquals(new BigDecimal("0.2"), closed.volume());
        assertEquals(new BigDecimal("4.0"), closed.openConversionRate());
        assertEquals(new BigDecimal("1.00"), report.closedProfitTotal());
    }

    @Test
    void parsesIkeReportAndOnlyWarnsAboutTheKnownAccountNumberQuirk() {
        ParsedReport report = parser.parse("IKE_10000002.xlsx", ReportFixtures.ikeReport());

        assertFalse(report.hasErrors(), report.issues().toString());
        assertEquals("10000002", report.accountNumber());
        assertEquals(1, report.issues().size());
        ReportIssue issue = report.issues().get(0);
        assertEquals(ReportIssue.Severity.WARNING, issue.severity());
        assertEquals("Open Positions", issue.location());

        ParsedCashOperation purchase = report.cashOperations().get(1);
        assertEquals("ISAC.UK", purchase.trade().ticker());
        assertEquals(new BigDecimal("1.0"), purchase.trade().volume());
        assertEquals(new BigDecimal("6.0"), purchase.trade().totalVolume());
        assertEquals("1000000004", purchase.positionId());

        var open = report.openPositions();
        assertNull(open.summary().get(0).currency());
        assertEquals("IKE", open.positions().get(0).product());
        assertEquals(new BigDecimal("120.0"), open.positions().get(0).currentPrice());
    }

    @Test
    void unknownOperationTypeBlocksTheImport() {
        ParsedReport report = parser.parse("PLN.xlsx", ReportFixtures.plnReport("Dividend", 50.18));

        assertTrue(report.hasErrors());
        assertTrue(report.issues().stream().anyMatch(issue -> issue.message().contains("Dividend")),
                report.issues().toString());
        assertEquals(7, report.cashOperations().size());
    }

    @Test
    void cashTotalMismatchBlocksTheImport() {
        ParsedReport report = parser.parse("PLN.xlsx", ReportFixtures.plnReport("Deposit", 99.99));

        assertTrue(report.hasErrors());
        assertTrue(report.issues().stream().anyMatch(issue -> issue.message().contains("Total")),
                report.issues().toString());
    }

    @Test
    void missingSheetsAreReportedAsErrors() {
        ParsedReport report = parser.parse("odd.xlsx", ReportFixtures.cashOnlyReport());

        assertTrue(report.hasErrors());
        List<String> locations = report.issues().stream().map(ReportIssue::location).toList();
        assertTrue(locations.contains("Closed Positions"));
        assertTrue(locations.contains("Open Positions"));
        assertTrue(report.cashOperations().isEmpty());
    }

    @Test
    void notAnXlsxFileIsRejected() {
        assertThrows(ReportFormatException.class, () -> parser.parse("x.xlsx", "not a workbook".getBytes()));
    }
}
