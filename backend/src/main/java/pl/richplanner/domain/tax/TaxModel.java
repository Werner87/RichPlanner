package pl.richplanner.domain.tax;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Explicit tax assumption: a flat rate applied to realised gains when value is withdrawn.
 *
 * <p>The rate is an editable assumption, not tax advice. {@link #DEFAULT_CAPITAL_GAINS_RATE} is only
 * a convenient preset for a regular (non-IKE) account; verify it against current law.
 */
public record TaxModel(BigDecimal gainsTaxRate) {

    public static final BigDecimal DEFAULT_CAPITAL_GAINS_RATE = new BigDecimal("0.19");

    public static final TaxModel NONE = new TaxModel(BigDecimal.ZERO);

    public TaxModel {
        Objects.requireNonNull(gainsTaxRate, "gainsTaxRate");
        if (gainsTaxRate.signum() < 0 || gainsTaxRate.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("gainsTaxRate must be within [0, 1]");
        }
    }

    public static TaxModel capitalGains(BigDecimal rate) {
        return new TaxModel(rate);
    }
}
