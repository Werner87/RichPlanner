package pl.richplanner.domain.simulation;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Something that changes the plan at one month of the simulation.
 *
 * <ul>
 *   <li>{@link Kind#DEPOSIT}: a one-off payment into the portfolio (a bonus, an inheritance). It adds to what was paid in
 *       and to the cost basis.</li>
 *   <li>{@link Kind#WITHDRAWAL}: a one-off payment out (a purchase). It can take at most what the portfolio holds. Tax
 *       is computed with the proportional method, and the cost basis shrinks in the same proportion.</li>
 *   <li>{@link Kind#CONTRIBUTION_CHANGE}: from that month the regular monthly contribution is the given amount (a raise,
 *       a pause with zero). The yearly indexation then continues from the new amount.</li>
 * </ul>
 *
 * @param month  1-based month of the simulation in which it happens, at the start of that month
 * @param amount positive for a deposit or withdrawal, zero or more for a contribution change
 */
public record LifeEvent(int month, Kind kind, BigDecimal amount) {

    public enum Kind {
        DEPOSIT,
        WITHDRAWAL,
        CONTRIBUTION_CHANGE
    }

    public LifeEvent {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(amount, "amount");
        if (month < 1) {
            throw new IllegalArgumentException("month must be at least 1");
        }
        if (kind == Kind.CONTRIBUTION_CHANGE ? amount.signum() < 0 : amount.signum() <= 0) {
            throw new IllegalArgumentException(
                    kind == Kind.CONTRIBUTION_CHANGE ? "amount must not be negative" : "amount must be positive");
        }
    }
}