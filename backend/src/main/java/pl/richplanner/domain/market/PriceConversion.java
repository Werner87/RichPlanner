package pl.richplanner.domain.market;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import pl.richplanner.domain.Rounding;

/** Turns an instrument's prices into zloty using the exchange rate known on or before each day. */
public final class PriceConversion {

    private PriceConversion() {}

    /** A price on a day, in the currency the caller asked for. */
    public record Quote(LocalDate day, BigDecimal price) {}

    /**
     * @param prices adjusted prices in the instrument's currency
     * @param fx     the zloty price of one unit of that currency; null when the instrument is already in zloty
     * @return quotes in ascending order; days before the first known rate are left out
     */
    public static List<Quote> toQuotes(List<PricePoint> prices, List<PricePoint> fx) {
        List<PricePoint> sortedPrices = prices.stream().sorted(Comparator.comparing(PricePoint::day)).toList();
        List<PricePoint> sortedFx = fx == null ? null : fx.stream().sorted(Comparator.comparing(PricePoint::day)).toList();
        List<Quote> quotes = new ArrayList<>(sortedPrices.size());
        int cursor = -1;
        for (PricePoint price : sortedPrices) {
            if (sortedFx == null) {
                quotes.add(new Quote(price.day(), price.adjClose()));
                continue;
            }
            while (cursor + 1 < sortedFx.size() && !sortedFx.get(cursor + 1).day().isAfter(price.day())) {
                cursor++;
            }
            if (cursor >= 0) {
                BigDecimal rate = sortedFx.get(cursor).close();
                quotes.add(new Quote(price.day(), Rounding.internal(price.adjClose().multiply(rate))));
            }
        }
        return quotes;
    }
}