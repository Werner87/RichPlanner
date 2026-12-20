package pl.richplanner.app;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import pl.richplanner.domain.report.OpenPositionsSnapshot;
import pl.richplanner.domain.report.ParsedClosedPosition;
import pl.richplanner.domain.report.ParsedReport;

/**
 * Builds position lots (one per XTB position ID) from a report. A lot's total volume is what is still
 * open plus what was closed; an ID may appear in both Open and Closed Positions after a partial close.
 */
final class LotAssembler {

    private LotAssembler() {}

    /**
     * @param openVolume   units still open (zero for a fully closed position)
     * @param closedVolume units closed so far
     */
    record LotData(
            String product,
            String positionId,
            String ticker,
            Instant openedAt,
            BigDecimal openPrice,
            BigDecimal openVolume,
            BigDecimal closedVolume) {

        BigDecimal totalVolume() {
            return openVolume.add(closedVolume);
        }
    }

    static List<LotData> assemble(ParsedReport report) {
        Map<String, Builder> byId = new LinkedHashMap<>();
        for (OpenPositionsSnapshot.OpenPosition position : report.openPositions().positions()) {
            Builder builder = byId.computeIfAbsent(position.positionId(), id -> new Builder());
            builder.product = position.product();
            builder.ticker = position.ticker();
            builder.openedAt = position.openTime();
            builder.openPrice = position.openPrice();
            builder.openVolume = builder.openVolume.add(position.volume());
        }
        for (ParsedClosedPosition closed : report.closedPositions()) {
            Builder builder = byId.computeIfAbsent(closed.positionId(), id -> new Builder());
            if (builder.openedAt == null) {
                builder.product = closed.product();
                builder.ticker = closed.ticker();
                builder.openedAt = closed.openTime();
                builder.openPrice = closed.openPrice();
            }
            builder.closedVolume = builder.closedVolume.add(closed.volume());
        }
        List<LotData> lots = new ArrayList<>();
        byId.forEach((id, b) -> lots.add(
                new LotData(b.product, id, b.ticker, b.openedAt, b.openPrice, b.openVolume, b.closedVolume)));
        return lots;
    }

    private static final class Builder {
        String product;
        String ticker;
        Instant openedAt;
        BigDecimal openPrice;
        BigDecimal openVolume = BigDecimal.ZERO;
        BigDecimal closedVolume = BigDecimal.ZERO;
    }
}
