package pl.richplanner.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Central rounding policy.
 *
 * <ul>
 *   <li>Money shown to the user or stored: 2 decimal places, {@link RoundingMode#HALF_UP}.</li>
 *   <li>Intermediate values inside a calculation (balances, factors): 15 decimal places,
 *       same rounding mode. Rounding to money happens only when a value is reported.</li>
 * </ul>
 */
public final class Rounding {

    public static final int MONEY_SCALE = 2;
    public static final int INTERNAL_SCALE = 15;
    public static final RoundingMode MODE = RoundingMode.HALF_UP;

    private Rounding() {}

    public static BigDecimal money(BigDecimal value) {
        return value.setScale(MONEY_SCALE, MODE);
    }

    public static BigDecimal internal(BigDecimal value) {
        return value.setScale(INTERNAL_SCALE, MODE);
    }
}
