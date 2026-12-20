package pl.richplanner.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.richplanner.domain.scenario.StartMode;
import pl.richplanner.domain.simulation.ValueBasis;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.xlsx.ReportFiles;
import pl.richplanner.infra.xlsx.ReportFixtures;
import pl.richplanner.infra.xlsx.XtbReportParser;

class SimulationServiceTest {

    @TempDir
    Path dir;

    private Database db;
    private SimulationService service;

    @BeforeEach
    void setUp() {
        db = Database.open(dir.resolve("t.db"));
        service = new SimulationService(
                new PortfolioService(db), Clock.fixed(Instant.parse("2026-12-20T15:00:00Z"), ZoneOffset.UTC));
    }

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static SimulationRequest manual(String capital, String contribution, String annualReturn, int months) {
        return new SimulationRequest(StartMode.MANUAL, null, d(capital), null, null, d(contribution), null,
                d(annualReturn), null, null, d("0.03"), null, months, null, null, null, null, null);
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertTrue(d(expected).compareTo(actual) == 0, "expected " + expected + " but was " + actual);
    }

    @Test
    void manualSimulationWithoutReturnAddsUpContributions() {
        SimulationResponse response = service.run(manual("1000", "100", "0", 12));

        assertEquals(1, response.scenarios().size());
        var points = response.scenarios().get(0).points();
        assertEquals(13, points.size());
        assertDecimal("2200", points.get(12).nominalValue());
        assertDecimal("2200", points.get(12).totalInvested());
        assertEquals(LocalDate.parse("2026-12-20"), response.start().startDate());
    }

    @Test
    void grossAndNetAreReportedSeparately() {
        var request = new SimulationRequest(StartMode.MANUAL, null, d("1000"), d("1000"), null, d("0"), null,
                d("0.10"), null, null, d("0"), null, 12, d("0.19"), null, null, null, null);

        var end = service.run(request).scenarios().get(0).points().get(12);

        assertDecimal("1100", end.nominalValue());
        assertDecimal("19", end.taxIfLiquidated());
        assertDecimal("1081", end.netValue());
    }

    @Test
    void threeScenariosAreOrderedAndNeedBothRates() {
        var request = new SimulationRequest(StartMode.MANUAL, null, d("1000"), null, null, d("100"), null,
                d("0.06"), d("0.02"), d("0.10"), d("0.03"), null, 120, null, null, null, null, null);

        var scenarios = service.run(request).scenarios();

        assertEquals(List.of("CONSERVATIVE", "BASE", "OPTIMISTIC"), scenarios.stream().map(SimulationResponse.Scenario::name).toList());
        var finals = scenarios.stream().map(s -> s.points().get(120).nominalValue()).toList();
        assertTrue(finals.get(0).compareTo(finals.get(1)) < 0 && finals.get(1).compareTo(finals.get(2)) < 0);

        var onlyOne = new SimulationRequest(StartMode.MANUAL, null, d("1000"), null, null, d("100"), null,
                d("0.06"), d("0.02"), null, d("0.03"), null, 12, null, null, null, null, null);
        assertThrows(IllegalArgumentException.class, () -> service.run(onlyOne));

        var disordered = new SimulationRequest(StartMode.MANUAL, null, d("1000"), null, null, d("100"), null,
                d("0.06"), d("0.08"), d("0.10"), d("0.03"), null, 12, null, null, null, null, null);
        assertThrows(IllegalArgumentException.class, () -> service.run(disordered));
    }

    @Test
    void goalIsFoundOrReportedAsNotReached() {
        var reached = new SimulationRequest(StartMode.MANUAL, null, d("1000"), null, null, d("100"), null,
                d("0"), null, null, d("0"), null, 24, null, d("2000"), ValueBasis.NOMINAL, null, null);
        var goal = service.run(reached).scenarios().get(0).goal();
        assertEquals(10, goal.month());
        assertNotNull(goal.date());

        var notReached = new SimulationRequest(StartMode.MANUAL, null, d("1000"), null, null, d("100"), null,
                d("0"), null, null, d("0"), null, 12, null, d("999999"), null, null, null);
        var missed = service.run(notReached).scenarios().get(0).goal();
        assertNull(missed.month());
        assertNull(missed.date());
    }

    @Test
    void incomeAndOneOffWithdrawalShowGrossTaxAndNet() {
        var request = new SimulationRequest(StartMode.MANUAL, null, d("1000"), d("1000"), null, d("0"), null,
                d("0.10"), null, null, d("0"), null, 12, d("0.19"), null, null, d("0.04"), d("550"));

        var scenario = service.run(request).scenarios().get(0);

        assertDecimal("44", scenario.income().annualGross());
        assertDecimal("3.67", scenario.income().monthlyGross());
        assertTrue(scenario.income().annualNet().compareTo(scenario.income().annualGross()) < 0);
        assertDecimal("550", scenario.withdrawal().gross());
        assertDecimal("9.5", scenario.withdrawal().tax());
        assertDecimal("540.5", scenario.withdrawal().net());
    }

    @Test
    void sensitivityShowsHowAssumptionsMoveTheResult() {
        var items = service.run(manual("1000", "100", "0.05", 60)).sensitivity();

        assertEquals(3, items.size());
        assertTrue(items.get(0).difference().signum() > 0);
        assertTrue(items.get(1).difference().signum() > 0);
        assertTrue(items.get(2).difference().signum() < 0);
        assertTrue(service.run(manual("1000", "0", "0.05", 60)).sensitivity().size() == 2);
    }

    @Test
    void sameInputGivesIdenticalOutput() {
        assertEquals(service.run(manual("1000", "100", "0.07", 120)), service.run(manual("1000", "100", "0.07", 120)));
    }

    @Test
    void rejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class, () -> service.run(manual("-1", "0", "0.05", 12)));
        assertThrows(IllegalArgumentException.class, () -> service.run(manual("1", "0", "0.05", 0)));
        assertThrows(IllegalArgumentException.class, () -> service.run(manual("1", "0", "0.05", 1201)));
        assertThrows(IllegalArgumentException.class, () -> service.run(manual("1", "-5", "0.05", 12)));
        var badTax = new SimulationRequest(StartMode.MANUAL, null, d("1"), null, null, d("0"), null, d("0.05"),
                null, null, d("0"), null, 12, d("1.5"), null, null, null, null);
        assertThrows(IllegalArgumentException.class, () -> service.run(badTax));
        var tooMuch = new SimulationRequest(StartMode.MANUAL, null, d("100"), null, null, d("0"), null, d("0"),
                null, null, d("0"), null, 12, null, null, null, null, d("101"));
        assertThrows(IllegalArgumentException.class, () -> service.run(tooMuch));
    }

    @Test
    void portfolioStartNeedsAnImportAndNeverChangesTheDatabase() {
        var fromPortfolio = new SimulationRequest(StartMode.PORTFOLIO, null, null, null, null, d("100"), null,
                d("0.05"), null, null, d("0.03"), null, 12, null, null, null, null, null);
        assertThrows(IllegalArgumentException.class, () -> service.run(fromPortfolio));

        var importer = new ImportService(db, new XtbReportParser(),
                Clock.fixed(Instant.parse("2026-12-20T15:00:00Z"), ZoneOffset.UTC));
        var preview = importer.preview(ReportFiles.of("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18)));
        importer.commit(preview, ImportOptions.defaultsFor(preview));
        var before = new PortfolioService(db).overview();

        var response = service.run(fromPortfolio);

        assertEquals(StartMode.PORTFOLIO, response.start().mode());
        assertDecimal("1250.18", response.start().initialCapital());
        assertDecimal("1250.18", response.scenarios().get(0).points().get(0).nominalValue());
        assertTrue(response.notes().stream().anyMatch(n -> n.contains("nie jest zmieniany")));
        assertEquals(before, new PortfolioService(db).overview());
    }

    private void importBoth() {
        var importer = new ImportService(db, new XtbReportParser(),
                Clock.fixed(Instant.parse("2026-12-20T15:00:00Z"), ZoneOffset.UTC));
        for (var entry : List.of(
                java.util.Map.entry("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18)),
                java.util.Map.entry("IKE_10000002.xlsx", ReportFixtures.ikeReport()))) {
            var preview = importer.preview(ReportFiles.of(entry.getKey(), entry.getValue()));
            importer.commit(preview, ImportOptions.defaultsFor(preview));
        }
    }

    private SimulationRequest.AccountSettings settings(long id, String contribution, String tax, String annualReturn) {
        return new SimulationRequest.AccountSettings(id, contribution == null ? null : d(contribution),
                tax == null ? null : d(tax), annualReturn == null ? null : d(annualReturn), null, null);
    }

    @Test
    void eachAccountGetsItsOwnContributionTaxAndReturnAndTheTotalIsTheirSum() {
        importBoth();
        var accounts = new PortfolioService(db).overview().accounts();
        long first = accounts.get(0).id();
        long second = accounts.get(1).id();
        var request = new SimulationRequest(StartMode.PORTFOLIO,
                List.of(settings(first, "100", "0.19", null), settings(second, "50", "0", "0.10")),
                null, null, null, d("0"), null, d("0.05"), null, null, d("0.03"), null, 60, null, null, null, null, null);

        var scenario = service.run(request).scenarios().get(0);

        assertEquals(2, scenario.parts().size());
        assertNull(scenario.annualReturn(), "accounts use different returns");
        var a = scenario.parts().get(0);
        var b = scenario.parts().get(1);
        assertDecimal("100", a.points().get(1).contribution());
        assertDecimal("50", b.points().get(1).contribution());
        assertDecimal("150", scenario.points().get(1).contribution());
        assertDecimal("0.05", a.annualReturn());
        assertDecimal("0.10", b.annualReturn());
        assertDecimal("0", b.points().get(60).taxIfLiquidated());
        assertTrue(a.points().get(60).taxIfLiquidated().signum() > 0);
        var total = scenario.points().get(60);
        assertDecimal(a.points().get(60).nominalValue().add(b.points().get(60).nominalValue()).toPlainString(), total.nominalValue());
        assertDecimal(a.points().get(60).taxIfLiquidated().toPlainString(), total.taxIfLiquidated());
        assertDecimal(a.points().get(60).netValue().add(b.points().get(60).netValue()).toPlainString(), total.netValue());
    }

    @Test
    void oneOffWithdrawalIsSplitByAccountValueAndTaxedPerAccount() {
        importBoth();
        var accounts = new PortfolioService(db).overview().accounts();
        var request = new SimulationRequest(StartMode.PORTFOLIO,
                List.of(settings(accounts.get(0).id(), "0", "0.19", null), settings(accounts.get(1).id(), "0", "0", null)),
                null, null, null, d("0"), null, d("0.05"), null, null, d("0"), null, 12, null, null, null, null, d("500"));

        var scenario = service.run(request).scenarios().get(0);

        assertDecimal("500", scenario.withdrawal().gross());
        assertDecimal(scenario.parts().get(0).withdrawal().tax().add(scenario.parts().get(1).withdrawal().tax()).toPlainString(),
                scenario.withdrawal().tax());
        assertDecimal("0", scenario.parts().get(1).withdrawal().tax());
        assertDecimal("500", scenario.parts().get(0).withdrawal().gross().add(scenario.parts().get(1).withdrawal().gross()));
    }

    @Test
    void accountWithoutOwnSettingsUsesTheDefaultsAndUnknownAccountsAreIgnored() {
        importBoth();
        var request = new SimulationRequest(StartMode.PORTFOLIO, null, null, null, null, d("20"), null, d("0.05"),
                null, null, d("0"), null, 12, d("0.19"), null, null, null, null);

        var response = service.run(request);

        assertEquals(2, response.start().parts().size());
        assertDecimal("20", response.start().parts().get(0).monthlyContribution());
        assertDecimal("0.19", response.start().parts().get(1).taxRate());
        assertDecimal("40", response.scenarios().get(0).points().get(1).contribution());

        var unknown = new SimulationRequest(StartMode.PORTFOLIO, List.of(settings(9999, "1", null, null)), null, null, null,
                d("0"), null, d("0.05"), null, null, d("0"), null, 12, null, null, null, null, null);
        assertThrows(IllegalArgumentException.class, () -> service.run(unknown));
    }}
