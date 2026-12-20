package pl.richplanner.app;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Cumulative money flows of each account, one point per day that had any cash operation. This is real
 * data from the reports' cash operations (they go back to the account's opening), so unlike valuations
 * it is known for every day, not only on import dates.
 *
 * <p>Between two points the values do not change. For one account, paid-in capital is
 * {@code capital + transfers}. For all accounts together use {@code capital} only: transfers between the
 * user's own accounts cancel out, but only when every account's report is imported.
 */
public record CapitalHistory(List<AccountCapital> accounts) {

    public record AccountCapital(long accountId, String name, List<Point> points) {}

    /**
     * @param capital   external deposits minus withdrawals so far
     * @param transfers net money moved to (positive) or from (negative) other own accounts so far
     * @param invested  net money put into instruments so far: purchases minus sales, at cost
     */
    public record Point(LocalDate date, BigDecimal capital, BigDecimal transfers, BigDecimal invested) {}
}