package pl.richplanner.domain.report;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One row of the Cash Operations sheet. {@code amount} is signed from the account's point of view.
 *
 * @param xtbId      operation ID from the report; unique per account
 * @param positionId XTB position the operation belongs to, null for non-trade operations
 * @param trade      parsed comment for BUY/SELL rows, null if absent or unparseable
 */
public record ParsedCashOperation(
        String xtbId,
        String xtbType,
        OperationKind kind,
        Instant time,
        BigDecimal amount,
        String product,
        String instrumentName,
        String ticker,
        String category,
        String positionId,
        String comment,
        TradeDetail trade) {}
