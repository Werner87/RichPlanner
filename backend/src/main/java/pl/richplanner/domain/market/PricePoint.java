package pl.richplanner.domain.market;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * One trading day. {@code adjClose} is the close adjusted for dividends and splits (total return);
 * it equals {@code close} when the source gives no adjustment.
 */
public record PricePoint(LocalDate day, BigDecimal close, BigDecimal adjClose) {

    public PricePoint {
        Objects.requireNonNull(day, "day");
        Objects.requireNonNull(close, "close");
        Objects.requireNonNull(adjClose, "adjClose");
        if (close.signum() <= 0 || adjClose.signum() <= 0) {
            throw new IllegalArgumentException("prices must be positive");
        }
    }
}