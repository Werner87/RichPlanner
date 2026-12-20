package pl.richplanner.domain.simulation;

import java.math.BigDecimal;
import pl.richplanner.domain.Rounding;

/**
 * Conversions between nominal, real and monthly rates.
 *
 * <p>All annual rates are effective annual rates written as fractions (0.07 = 7%).
 */
public final class RateConverter {

    private static final double ONE_TWELFTH = 1.0 / 12.0;

    private RateConverter() {}

    /** Fisher equation: {@code (1 + nominal) / (1 + inflation) - 1}. Inflation is deducted exactly once. */
    public static BigDecimal realFromNominal(BigDecimal nominal, BigDecimal inflation) {
        BigDecimal deflator = BigDecimal.ONE.add(inflation);
        if (deflator.signum() <= 0) {
            throw new IllegalArgumentException("inflation must be greater than -100%");
        }
        return BigDecimal.ONE.add(nominal).divide(deflator, Rounding.INTERNAL_SCALE, Rounding.MODE).subtract(BigDecimal.ONE);
    }

    /** Inverse of {@link #realFromNominal}: {@code (1 + real) * (1 + inflation) - 1}. */
    public static BigDecimal nominalFromReal(BigDecimal real, BigDecimal inflation) {
        return BigDecimal.ONE.add(real).multiply(BigDecimal.ONE.add(inflation)).subtract(BigDecimal.ONE);
    }

    /**
     * Monthly growth factor equivalent to an effective annual rate: {@code (1 + annual)^(1/12)}.
     *
     * <p>Uses {@link StrictMath} so the result is bit-for-bit identical on every platform, which keeps
     * simulations deterministic. The factor is computed once per run and rounded to the internal scale.
     */
    public static BigDecimal monthlyFactor(BigDecimal annualRate) {
        BigDecimal base = BigDecimal.ONE.add(annualRate);
        if (base.signum() <= 0) {
            throw new IllegalArgumentException("annual rate must be greater than -100%");
        }
        if (annualRate.signum() == 0) {
            return Rounding.internal(BigDecimal.ONE);
        }
        double factor = StrictMath.pow(base.doubleValue(), ONE_TWELFTH);
        return Rounding.internal(BigDecimal.valueOf(factor));
    }
}
