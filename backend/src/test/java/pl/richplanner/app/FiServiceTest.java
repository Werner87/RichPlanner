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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.richplanner.domain.scenario.StartMode;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.xlsx.ReportFiles;
import pl.richplanner.infra.xlsx.ReportFixtures;
import pl.richplanner.infra.xlsx.XtbReportParser;

class FiServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T15:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path dir;

    private Database db;
    private FiService service;

    @BeforeEach
    void setUp() {
        db = Database.open(dir.resolve("t.db"));
        service = new FiService(new PortfolioService(db), CLOCK);
    }

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertTrue(d(expected).compareTo(actual) == 0, "expected " + expected + " but was " + actual);
    }

    private static FiRequest manual(String capital, String expenses, String contribution, Integer targetYears, Integer age) {
        return new FiRequest(StartMode.MANUAL, d(capital), d(expenses), d("0.04"), null, null, d(contribution), null,
                d("0.07"), d("0.03"), null, 40, age, targetYears, null, null);
    }

    @Test
    void threeVariantsAreOrderedAndStandardHasTheExpectedFiNumber() {
        FiResponse response = service.run(manual("100000", "4000", "2000", null, null));

        assertEquals(3, response.variants().size());
        assertEquals("LEAN", response.variants().get(0).name());
        assertEquals("STANDARD", response.variants().get(1).name());
        assertEquals("FAT", response.variants().get(2).name());
        assertDecimal("1200000.00", response.variants().get(1).fiNumber());
        assertDecimal("840000.00", response.variants().get(0).fiNumber());
        assertDecimal("1560000.00", response.variants().get(2).fiNumber());
        assertTrue(response.variants().get(0).fiNumber().compareTo(response.variants().get(2).fiNumber()) < 0);
    }

    @Test
    void progressAndMissingAreMeasuredAgainstTheStartingCapital() {
        var standard = service.run(manual("300000", "4000", "0", null, null)).variants().get(1);

        assertDecimal("0.25", standard.progress());
        assertDecimal("900000.00", standard.missing());
        assertEquals(false, standard.reached());
    }

    @Test
    void alreadyIndependentWhenCapitalExceedsTheNumber() {
        var standard = service.run(manual("2000000", "4000", "0", null, null)).variants().get(1);

        assertEquals(true, standard.reached());
        assertEquals(0, standard.months());
        assertDecimal("0", standard.missing());
        assertEquals(LocalDate.parse("2026-12-20"), standard.date());
    }

    @Test
    void timeToIndependenceFallsWithHigherContributionsAndIsNullWhenOutOfReach() {
        var slow = service.run(manual("0", "4000", "2000", null, null)).variants().get(1);
        var fast = service.run(manual("0", "4000", "6000", null, null)).variants().get(1);
        var never = service.run(manual("0", "4000", "10", null, null)).variants().get(1);

        assertNotNull(slow.months());
        assertTrue(fast.months() < slow.months());
        assertNull(never.months());
        assertNull(never.date());
        assertNull(never.ageAtFi());
    }

    @Test
    void ageAtIndependenceIsCurrentAgePlusTheTimeNeeded() {
        var standard = service.run(manual("0", "4000", "4000", null, 30)).variants().get(1);

        assertEquals(30 + (int) Math.round(standard.months() / 12.0), standard.ageAtFi());
    }

    @Test
    void taxOnWithdrawalsRaisesTheNumberAndIsReportedSeparately() {
        var untaxed = service.run(manual("0", "4000", "2000", null, null)).variants().get(1);
        var taxedRequest = new FiRequest(StartMode.MANUAL, d("0"), d("4000"), d("0.04"), d("0.19"), d("0.5"), d("2000"), null,
                d("0.07"), d("0.03"), null, 40, null, null, null, null);
        var taxed = service.run(taxedRequest).variants().get(1);

        assertTrue(taxed.fiNumber().compareTo(untaxed.fiNumber()) > 0);
        assertTrue(taxed.annualTax().signum() > 0);
        assertDecimal("0", untaxed.annualTax());
        assertDecimal("48000.00", taxed.annualNet());
        assertDecimal("48000", taxed.annualGross().subtract(taxed.annualTax()).setScale(0, java.math.RoundingMode.HALF_UP));
    }

    @Test
    void targetYearsGiveRequiredContributionAndCoastNumber() {
        FiResponse response = service.run(manual("50000", "4000", "500", 20, null));

        assertNotNull(response.target());
        assertEquals(20, response.target().years());
        assertEquals(true, response.target().achievable());
        assertTrue(response.target().requiredMonthly().signum() > 0);
        assertDecimal("500", response.target().currentMonthly());
        var standard = response.variants().get(1);
        assertNotNull(standard.coastNumber());
        assertTrue(standard.coastNumber().compareTo(standard.fiNumber()) < 0);
    }

    @Test
    void withTheRequiredContributionTheStandardLevelIsReachedInTime() {
        FiResponse first = service.run(manual("50000", "4000", "500", 20, null));
        String required = first.target().requiredMonthly().toPlainString();

        var second = service.run(manual("50000", "4000", required, 20, null)).variants().get(1);

        assertNotNull(second.months());
        assertTrue(second.months() <= 240, "months " + second.months());
    }

    @Test
    void leversShowTheirEffectAsADifferenceInMonths() {
        FiResponse response = service.run(manual("50000", "4000", "2000", null, null));
        var standard = response.variants().get(1);

        assertTrue(response.levers().size() >= 4);
        for (var lever : response.levers()) {
            if (lever.months() != null && standard.months() != null) {
                assertEquals(lever.months() - standard.months(), lever.deltaMonths());
            }
        }
        var lowerExpenses = response.levers().get(0);
        assertTrue(lowerExpenses.deltaMonths() <= 0);
    }

    @Test
    void pathStartsAtTheCapitalAndCoversTheHorizon() {
        FiResponse response = service.run(manual("100000", "4000", "2000", null, null));

        assertEquals(481, response.path().size());
        assertDecimal("100000", response.path().get(0).realValue());
        assertTrue(response.notes().stream().anyMatch(n -> n.contains("Stopa wypłaty")));
    }

    @Test
    void invalidInputsAreRejectedWithAMessage() {
        assertThrows(IllegalArgumentException.class, () -> service.run(manual("1000", "0", "0", null, null)));
        assertThrows(IllegalArgumentException.class, () -> service.run(new FiRequest(StartMode.MANUAL, d("1"), d("4000"),
                d("0.2"), null, null, null, null, d("0.07"), d("0.03"), null, null, null, null, null, null)));
        assertThrows(IllegalArgumentException.class, () -> service.run(new FiRequest(StartMode.MANUAL, null, d("4000"),
                d("0.04"), null, null, null, null, d("0.07"), d("0.03"), null, null, null, null, null, null)));
        assertThrows(IllegalArgumentException.class, () -> service.run(manual("1000", "4000", "0", 50, null)));
        assertThrows(IllegalArgumentException.class, () -> service.run(manual("1000", "4000", "-5", null, null)));
        assertThrows(IllegalArgumentException.class, () -> service.run(new FiRequest(null, d("1"), d("4000"),
                d("0.04"), null, null, null, null, d("0.07"), d("0.03"), null, null, null, null, null, null)));
    }

    @Test
    void portfolioStartNeedsAnImportAndUsesNetWorth() {
        var request = new FiRequest(StartMode.PORTFOLIO, null, d("4000"), d("0.04"), null, null, d("100"), null,
                d("0.07"), d("0.03"), null, null, null, null, null, null);
        assertThrows(IllegalArgumentException.class, () -> service.run(request));

        var importer = new ImportService(db, new XtbReportParser(), CLOCK);
        var preview = importer.preview(ReportFiles.of("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18)));
        importer.commit(preview, ImportOptions.defaultsFor(preview));
        var before = new PortfolioService(db).overview();

        FiResponse response = service.run(request);

        assertEquals(StartMode.PORTFOLIO, response.start().mode());
        assertDecimal("1250.18", response.start().capital());
        assertEquals(before, new PortfolioService(db).overview());
    }
}
