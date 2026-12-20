package pl.richplanner.domain.report;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * The Open Positions sheet: a valuation as of the moment the report was generated. It is a single
 * snapshot; it says nothing about earlier valuations.
 */
public record OpenPositionsSnapshot(
        Instant asOf,
        List<ProductMetric> summary,
        List<InstrumentAggregate> aggregates,
        List<OpenPosition> positions) {

    public OpenPositionsSnapshot {
        summary = List.copyOf(summary);
        aggregates = List.copyOf(aggregates);
        positions = List.copyOf(positions);
    }

    /** A summary line such as "Investment Plans / Open position value / 5705.62 / PLN". */
    public record ProductMetric(String product, String metric, BigDecimal amount, String currency) {}

    /** The per-instrument line that sums all lots of one instrument within a product. */
    public record InstrumentAggregate(
            String product,
            String instrumentName,
            String ticker,
            String category,
            BigDecimal volume,
            BigDecimal value,
            BigDecimal averageOpenPrice,
            BigDecimal netProfit) {}

    /**
     * A single open lot. {@code value} and {@code netProfit} are in the account currency;
     * {@code currentPrice} and {@code openPrice} in the instrument's quote currency.
     */
    public record OpenPosition(
            String product,
            String positionId,
            String ticker,
            String side,
            BigDecimal volume,
            BigDecimal value,
            BigDecimal currentPrice,
            BigDecimal openPrice,
            Instant openTime,
            BigDecimal netProfit) {}
}
