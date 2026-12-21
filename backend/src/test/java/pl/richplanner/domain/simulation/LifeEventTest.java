package pl.richplanner.domain.simulation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.richplanner.domain.tax.TaxModel;

class LifeEventTest {

    private static final SimulationEngine ENGINE = new SimulationEngine();
    private static final LocalDate START = LocalDate.parse("2026-01-01");

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertTrue(d(expected).compareTo(actual) == 0, "expected " + expected + " but was " + actual);
    }

    private static SimulationParams params(String capital, String basis, String contribution, int months, String tax, LifeEvent... events) {
        return new SimulationParams(d(capital), d(basis), d(contribution), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, months, START,
                d(tax).signum() == 0 ? TaxModel.NONE : TaxModel.capitalGains(d(tax)), List.of(events));
    }

    @Test
    void aDepositAddsToTheBalanceWhatWasPaidInAndTheCostBasis() {
        var result = ENGINE.run(params("1000", "1000", "0", 6, "0", new LifeEvent(3, LifeEvent.Kind.DEPOSIT, d("500"))));

        assertDecimal("1000", result.pointAt(2).nominalValue());
        assertDecimal("1500", result.pointAt(3).nominalValue());
        assertDecimal("1500", result.finalPoint().totalInvested());
        assertDecimal("1500", result.finalPoint().costBasis());
        assertEquals(1, result.appliedEvents().size());
        assertEquals(3, result.appliedEvents().get(0).month());
        assertEquals(LocalDate.parse("2026-04-01"), result.appliedEvents().get(0).date());
    }

    @Test
    void anUntaxedWithdrawalReducesTheBalanceAndWhatWasPaidIn() {
        var result = ENGINE.run(params("1000", "1000", "0", 4, "0", new LifeEvent(2, LifeEvent.Kind.WITHDRAWAL, d("400"))));

        assertDecimal("600", result.finalPoint().nominalValue());
        assertDecimal("600", result.finalPoint().totalInvested());
        assertDecimal("0", result.appliedEvents().get(0).tax());
        assertDecimal("400", result.appliedEvents().get(0).applied());
    }

    @Test
    void aTaxedWithdrawalPaysTaxOnItsShareOfTheGainAndShrinksTheBasisProportionally() {
        // 2000 held, 1000 paid in: half of the portfolio is gain. Withdrawing 1000 takes 500 of gain: 19% = 95.
        var result = ENGINE.run(params("2000", "1000", "0", 3, "0.19", new LifeEvent(1, LifeEvent.Kind.WITHDRAWAL, d("1000"))));

        var applied = result.appliedEvents().get(0);
        assertDecimal("1000", applied.applied());
        assertDecimal("95", applied.tax());
        assertDecimal("1000", result.finalPoint().nominalValue());
        assertDecimal("500", result.finalPoint().costBasis());
        assertDecimal("95", result.finalPoint().taxIfLiquidated());
    }

    @Test
    void aWithdrawalIsLimitedToWhatThePortfolioHolds() {
        var result = ENGINE.run(params("1000", "1000", "0", 3, "0", new LifeEvent(1, LifeEvent.Kind.WITHDRAWAL, d("5000"))));

        assertDecimal("5000", result.appliedEvents().get(0).requested());
        assertDecimal("1000", result.appliedEvents().get(0).applied());
        assertDecimal("0", result.finalPoint().nominalValue());
    }

    @Test
    void aContributionChangeAppliesFromThatMonth() {
        var result = ENGINE.run(params("0", "0", "100", 5, "0", new LifeEvent(3, LifeEvent.Kind.CONTRIBUTION_CHANGE, d("300"))));

        assertDecimal("200", result.pointAt(2).nominalValue());
        assertDecimal("1100", result.finalPoint().nominalValue());
        assertTrue(result.appliedEvents().isEmpty());
    }

    @Test
    void aPauseIsTwoContributionChanges() {
        var result = ENGINE.run(params("0", "0", "100", 5, "0",
                new LifeEvent(2, LifeEvent.Kind.CONTRIBUTION_CHANGE, BigDecimal.ZERO),
                new LifeEvent(4, LifeEvent.Kind.CONTRIBUTION_CHANGE, d("100"))));

        assertDecimal("300", result.finalPoint().nominalValue());
    }

    @Test
    void depositsComeBeforeWithdrawalsInTheSameMonth() {
        var result = ENGINE.run(params("0", "0", "0", 2, "0",
                new LifeEvent(1, LifeEvent.Kind.WITHDRAWAL, d("300")),
                new LifeEvent(1, LifeEvent.Kind.DEPOSIT, d("500"))));

        assertDecimal("200", result.finalPoint().nominalValue());
    }

    @Test
    void eventsOutsideTheHorizonOrInvalidAmountsAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> params("1000", "1000", "0", 6, "0", new LifeEvent(7, LifeEvent.Kind.DEPOSIT, d("1"))));
        assertThrows(IllegalArgumentException.class, () -> new LifeEvent(0, LifeEvent.Kind.DEPOSIT, d("1")));
        assertThrows(IllegalArgumentException.class, () -> new LifeEvent(1, LifeEvent.Kind.DEPOSIT, BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new LifeEvent(1, LifeEvent.Kind.WITHDRAWAL, d("-5")));
        assertThrows(IllegalArgumentException.class, () -> new LifeEvent(1, LifeEvent.Kind.CONTRIBUTION_CHANGE, d("-5")));
    }

    @Test
    void shorteningTheHorizonDropsEventsThatNoLongerFit() {
        var longer = params("1000", "1000", "0", 12, "0",
                new LifeEvent(3, LifeEvent.Kind.DEPOSIT, d("1")), new LifeEvent(10, LifeEvent.Kind.DEPOSIT, d("1")));

        assertEquals(1, longer.withHorizonMonths(6).events().size());
        assertEquals(2, longer.withMonthlyContribution(d("10")).events().size());
    }

    @Test
    void withoutEventsNothingChanges() {
        var plain = new SimulationParams(d("1000"), d("1000"), d("100"), BigDecimal.ZERO, d("0.07"), d("0.03"),
                BigDecimal.ZERO, 24, START, TaxModel.capitalGains(d("0.19")));
        var withEmpty = plain.withEvents(List.of());

        assertEquals(ENGINE.run(plain).points(), ENGINE.run(withEmpty).points());
        assertTrue(ENGINE.run(plain).appliedEvents().isEmpty());
    }
}