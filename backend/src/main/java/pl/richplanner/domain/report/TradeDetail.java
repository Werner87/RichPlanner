package pl.richplanner.domain.report;

import java.math.BigDecimal;

/**
 * Trade data read from the comment of a purchase/sale cash operation, e.g.
 * {@code OPEN BUY ISAC.UK 1.0/6.0 @ 110.000}.
 *
 * @param action      OPEN (position opened) or CLOSE (position closed)
 * @param side        BUY or SELL (the direction of the position)
 * @param ticker      null when the comment omits it (the PLN account does)
 * @param volume      units in this fill
 * @param totalVolume units of the whole position when the comment gives it, otherwise null
 * @param price       price in the instrument's quote currency
 */
public record TradeDetail(
        String action, String side, String ticker, BigDecimal volume, BigDecimal totalVolume, BigDecimal price) {}
