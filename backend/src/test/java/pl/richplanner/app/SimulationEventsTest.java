package pl.richplanner.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.richplanner.app.SimulationRequest.EventRequest;
import pl.richplanner.domain.scenario.StartMode;
import pl.richplanner.domain.simulation.LifeEvent;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.xlsx.ReportFiles;
import pl.richplanner.infra.xlsx.ReportFixtures;
import pl.richplanner.infra.xlsx.XtbReportParser;

class SimulationEventsTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T15:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path dir;

    private Database db;
    private SimulationService service;

    @BeforeEach
    void setUp() {
        db = Database.open(dir.resolve("t.db"));
        service = new SimulationService(new PortfolioService(db), CLOCK);
    }

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertTrue(d(expected).compareTo(actual) == 0, "expected " + expected + " but was " + actual);
    }

    private static SimulationRequest manual(String capital, String basis, String tax, EventRequest... events) {
        return new SimulationRequest(StartMode.MANUAL, null, d(capital), d(basis), "2026-01-01", d("0"), null, d("0"),
                null, null, d("0"), null, 12, d(tax), null, null, null, null, List.of(events));
    }

    private static EventRequest event(String date, LifeEvent.Kind kind, String amount) {
        return new EventRequest(null, date, kind, d(amount));
    }

    @Test
    void aDepositOnADateAddsToTheFinalValueAndIsDescribed() {
        var response = service.run(manual("1000", "1000", "0", event("2026-07-15", LifeEvent.Kind.DEPOSIT, "500")));

        var points = response.scenarios().get(0).points();
        assertDecimal("1000", points.get(5).nominalValue());
        assertDecimal("1500", points.get(6).nominalValue());
        assertDecimal("1500", points.get(12).nominalValue());
        assertTrue(response.notes().stream().anyMatch(n -> n.contains("Wpłata jednorazowa 500.00 zł w 2026-07")));
    }

    @Test
    void aTaxedWithdrawalReportsItsTaxInANote() {
        var response = service.run(manual("2000", "1000", "0.19", event("2026-02-01", LifeEvent.Kind.WITHDRAWAL, "1000")));

        assertDecimal("1000", response.scenarios().get(0).points().get(12).nominalValue());
        assertTrue(response.notes().stream().anyMatch(n -> n.contains("podatek 95.00 zł") && n.contains("do ręki 905.00 zł")),
                response.notes().toString());
    }

    @Test
    void aWithdrawalLargerThanThePortfolioIsLimitedAndSaysSo() {
        var response = service.run(manual("1000", "1000", "0", event("2026-03-01", LifeEvent.Kind.WITHDRAWAL, "9999")));

        assertDecimal("0", response.scenarios().get(0).points().get(12).nominalValue());
        assertTrue(response.notes().stream().anyMatch(n -> n.contains("mniej niż żądane 9999.00 zł")));
    }

    @Test
    void aContributionChangeIsDescribedAndUsedFromItsMonth() {
        var response = service.run(manual("0", "0", "0", event("2026-07-01", LifeEvent.Kind.CONTRIBUTION_CHANGE, "100")));

        // From month 6 (July) 100 a month: months 6..12 = 7 payments.
        assertDecimal("700", response.scenarios().get(0).points().get(12).nominalValue());
        assertTrue(response.notes().stream().anyMatch(n -> n.contains("wpłata miesięczna wynosi 100.00 zł")));
    }

    @Test
    void datesOutsideTheSimulationAndBadInputAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> service.run(manual("1000", "1000", "0", event("2026-01-20", LifeEvent.Kind.DEPOSIT, "1"))));
        assertThrows(IllegalArgumentException.class,
                () -> service.run(manual("1000", "1000", "0", event("2028-01-01", LifeEvent.Kind.DEPOSIT, "1"))));
        assertThrows(IllegalArgumentException.class,
                () -> service.run(manual("1000", "1000", "0", event("jutro", LifeEvent.Kind.DEPOSIT, "1"))));
        assertThrows(IllegalArgumentException.class,
                () -> service.run(manual("1000", "1000", "0", event("2026-05-01", LifeEvent.Kind.DEPOSIT, "0"))));
        assertThrows(IllegalArgumentException.class,
                () -> service.run(manual("1000", "1000", "0", new EventRequest(null, "2026-05-01", null, d("5")))));
    }

    @Test
    void withTwoAccountsTheEventNeedsAnAccountAndOnlyThatAccountChanges() {
        var importer = new ImportService(db, new XtbReportParser(), CLOCK);
        for (var entry : List.of(
                Map.entry("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18)),
                Map.entry("IKE_10000002.xlsx", ReportFixtures.ikeReport()))) {
            var preview = importer.preview(ReportFiles.of(entry.getKey(), entry.getValue()));
            importer.commit(preview, ImportOptions.defaultsFor(preview));
        }
        var accounts = new PortfolioService(db).overview().accounts();
        long first = accounts.get(0).id();

        SimulationRequest withoutAccount = portfolio(new EventRequest(null, nextYear(), LifeEvent.Kind.DEPOSIT, d("1000")));
        assertThrows(IllegalArgumentException.class, () -> service.run(withoutAccount));
        assertThrows(IllegalArgumentException.class,
                () -> service.run(portfolio(new EventRequest(999999L, nextYear(), LifeEvent.Kind.DEPOSIT, d("1000")))));

        var plain = service.run(portfolio());
        var withEvent = service.run(portfolio(new EventRequest(first, nextYear(), LifeEvent.Kind.DEPOSIT, d("1000"))));

        BigDecimal base = plain.scenarios().get(0).points().get(12).nominalValue();
        BigDecimal changed = withEvent.scenarios().get(0).points().get(12).nominalValue();
        assertDecimal("1000", changed.subtract(base));
        assertEquals(plain.scenarios().get(0).parts().get(1).points().get(12).nominalValue(),
                withEvent.scenarios().get(0).parts().get(1).points().get(12).nominalValue());
    }

    private static String nextYear() {
        return "2027-03-01";
    }

    private static SimulationRequest portfolio(EventRequest... events) {
        return new SimulationRequest(StartMode.PORTFOLIO, null, null, null, null, d("0"), null, d("0"), null, null,
                d("0"), null, 24, null, null, null, null, null, List.of(events));
    }
}