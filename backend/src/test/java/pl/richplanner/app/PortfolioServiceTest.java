package pl.richplanner.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.richplanner.app.PortfolioOverview.AccountView;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.xlsx.ReportFiles;
import pl.richplanner.infra.xlsx.ReportFixtures;
import pl.richplanner.infra.xlsx.XtbReportParser;

class PortfolioServiceTest {

    @TempDir
    Path dir;

    private ImportService importer;
    private PortfolioService portfolio;

    @BeforeEach
    void setUp() {
        Database db = Database.open(dir.resolve("t.db"));
        importer = new ImportService(db, new XtbReportParser(), Clock.fixed(Instant.parse("2026-12-20T15:00:00Z"), ZoneOffset.UTC));
        portfolio = new PortfolioService(db);
    }

    private void importFile(String name, byte[] content) {
        FilePreview preview = importer.preview(ReportFiles.of(name, content));
        importer.commit(preview, ImportOptions.defaultsFor(preview));
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertTrue(new BigDecimal(expected).compareTo(actual) == 0, "expected " + expected + " but was " + actual);
    }

    @Test
    void emptyDatabaseGivesAnEmptyPortfolio() {
        PortfolioOverview overview = portfolio.overview();

        assertTrue(overview.accounts().isEmpty());
        assertDecimal("0", overview.totals().netWorth());
        assertNull(overview.totals().profitRatio());
        assertNull(overview.totals().oldestAsOf());
    }

    @Test
    void valuesMainAccountFromTheLatestImport() {
        importFile("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18));

        AccountView account = portfolio.overview().accounts().get(0);

        assertDecimal("50.18", account.cash());
        assertDecimal("1200.0", account.positionsValue());
        assertDecimal("1250.18", account.netWorth());
        assertEquals(1, account.holdings().size());
        assertEquals("ISAC.UK", account.holdings().get(0).ticker());
        assertDecimal("3.0", account.holdings().get(0).volume());
        assertDecimal("1", account.holdings().get(0).share());
        assertEquals(2, account.products().size());
    }

    @Test
    void capitalCountsExternalMoneyAndTransfersBetweenAccountsButNotBetweenProducts() {
        importFile("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18));

        AccountView account = portfolio.overview().accounts().get(0);

        assertDecimal("1500", account.deposits());
        assertDecimal("50", account.withdrawals());
        // -1000 to the IKE account; the 500 moved between products nets to zero
        assertDecimal("-1000", account.transfersNet());
        assertDecimal("450", account.capital());
        assertDecimal("800.18", account.profit());
        assertDecimal("1.778178", account.profitRatio());
    }

    @Test
    void profitIsGrossAndRatioIsRoundedExplicitly() {
        importFile("IKE_10000002.xlsx", ReportFixtures.ikeReport());

        AccountView account = portfolio.overview().accounts().get(0);

        assertDecimal("3300.28", account.netWorth());
        assertDecimal("3000", account.capital());
        assertDecimal("300.28", account.profit());
        assertDecimal("0.100093", account.profitRatio());
    }

    @Test
    void totalsCountExternalCapitalOnceAndFlagUnbalancedTransfers() {
        importFile("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18));
        importFile("IKE_10000002.xlsx", ReportFixtures.ikeReport());

        PortfolioOverview.Totals totals = portfolio.overview().totals();

        assertDecimal("4000", totals.positionsValue());
        assertDecimal("550.46", totals.cash());
        assertDecimal("4550.46", totals.netWorth());
        assertDecimal("1450", totals.capital());
        assertDecimal("3100.46", totals.profit());
        // the fixtures move 1000 out of the main account but 3000 into IKE, so the transfers do not cancel
        assertDecimal("2000", totals.transfersImbalance());
        assertEquals(Instant.parse("2026-12-20T15:00:00Z").isAfter(totals.oldestAsOf()), true);
    }

    @Test
    void laterImportReplacesTheValuationButKeepsHistory() {
        importFile("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18));
        FilePreview second = importer.preview(new ReportFiles.ReportFile("PLN_second.xlsx",
                ReportFixtures.plnReport("Deposit", 50.18), "other-sha"));
        importer.commit(second, ImportOptions.defaultsFor(second));

        PortfolioOverview overview = portfolio.overview();

        assertEquals(1, overview.accounts().size());
        assertDecimal("1250.18", overview.accounts().get(0).netWorth());
        assertEquals(2, importer.history().size());
    }

    @Test
    void historyHasOneRealPointPerImportAndNothingInvented() {
        assertTrue(portfolio.history().accounts().isEmpty());

        importFile("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18));

        PortfolioHistory history = portfolio.history();
        assertEquals(1, history.accounts().size());
        PortfolioHistory.AccountSeries series = history.accounts().get(0);
        assertEquals(1, series.points().size());
        assertDecimal("1200.0", series.points().get(0).positionsValue());
        assertDecimal("50.18", series.points().get(0).cash());
        assertDecimal("1250.18", series.points().get(0).netWorth());

        FilePreview second = importer.preview(new ReportFiles.ReportFile("PLN_second.xlsx",
                ReportFixtures.plnReport("Deposit", 50.18), "other-sha"));
        importer.commit(second, ImportOptions.defaultsFor(second));
        assertEquals(2, portfolio.history().accounts().get(0).points().size());
    }

    @Test
    void capitalHistoryAccumulatesRealCashFlowsPerDay() {
        assertTrue(portfolio.capitalHistory().accounts().isEmpty());

        importFile("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18));

        CapitalHistory.AccountCapital account = portfolio.capitalHistory().accounts().get(0);
        java.util.List<CapitalHistory.Point> points = account.points();
        assertEquals(5, points.size());
        for (int i = 1; i < points.size(); i++) {
            assertTrue(points.get(i).date().isAfter(points.get(i - 1).date()));
        }
        // first day: deposit 1500 and an IKE transfer of -1000
        assertDecimal("1500", points.get(0).capital());
        assertDecimal("-1000", points.get(0).transfers());
        assertDecimal("0", points.get(0).invested());
        // the 400 purchase raises "invested" only
        assertDecimal("400", points.get(2).invested());
        // end: 1500 deposited, 50 withdrawn; the move between own products nets to zero
        CapitalHistory.Point last = points.get(points.size() - 1);
        assertDecimal("1450", last.capital());
        assertDecimal("-1000", last.transfers());
        assertDecimal("400", last.invested());
    }
}