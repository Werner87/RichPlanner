package pl.richplanner.app;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Valuation of each account at the moments it was imported. Only real report data: one point per
 * completed import, never interpolated or reconstructed, so an account imported once has one point.
 */
public record PortfolioHistory(List<AccountSeries> accounts) {

    public record AccountSeries(long accountId, String name, List<Point> points) {}

    /** Amounts in PLN as of {@code asOf}, the time the report was generated. */
    public record Point(Instant asOf, BigDecimal positionsValue, BigDecimal cash, BigDecimal netWorth) {}
}
