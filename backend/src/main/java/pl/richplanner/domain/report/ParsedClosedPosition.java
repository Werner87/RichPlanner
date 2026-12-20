package pl.richplanner.domain.report;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One row of the Closed Positions sheet. Prices are in the instrument's quote currency, values in the
 * account currency. The conversion rates are null when the report leaves them empty.
 */
public record ParsedClosedPosition(
        String positionId,
        String product,
        String instrumentName,
        String ticker,
        String category,
        String side,
        BigDecimal volume,
        BigDecimal openPrice,
        Instant openTime,
        BigDecimal closePrice,
        Instant closeTime,
        BigDecimal purchaseValue,
        BigDecimal saleValue,
        BigDecimal profitLoss,
        BigDecimal commission,
        BigDecimal openConversionRate,
        BigDecimal closeConversionRate) {}
