package pl.richplanner.domain;

import static pl.richplanner.domain.TestMoney.assertMoney;
import static pl.richplanner.domain.TestMoney.bd;

import org.junit.jupiter.api.Test;

class RoundingTest {

    @Test
    void roundsMoneyHalfUp() {
        assertMoney("2.35", Rounding.money(bd("2.345")));
        assertMoney("2.34", Rounding.money(bd("2.344")));
    }

    @Test
    void roundsNegativeMoneyAwayFromZeroOnTie() {
        assertMoney("-2.35", Rounding.money(bd("-2.345")));
    }
}
