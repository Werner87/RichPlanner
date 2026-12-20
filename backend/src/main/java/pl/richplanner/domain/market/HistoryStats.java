package pl.richplanner.domain.market;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import pl.richplanner.domain.Rounding;
import pl.richplanner.domain.market.PriceConversion.Quote;

/**
 * What the price history says, as plain statistics. They describe the past and are not a forecast.
 * They are statistics, not money, so they are computed in double and rounded to six places.
 */
public final class HistoryStats {

    private HistoryStats() {}

    /** Compound yearly growth over the last {@code years} years of the history. */
    public record Window(int years, BigDecimal cagr) {}

    /**
     * @param cagr        compound yearly growth over the whole history
     * @param volatility  yearly standard deviation of monthly returns; null with less than 13 months of data
     * @param maxDrawdown worst fall from a peak to a later low, as a negative fraction
     */
    public record Stats(
            LocalDate from,
            LocalDate to,
            BigDecimal years,
            int observations,
            BigDecimal cagr,
            BigDecimal volatility,
            BigDecimal maxDrawdown,
            List<Window> windows) {}

    private static final int[] WINDOWS = {1, 3, 5, 10};
    private static final double DAYS_PER_YEAR = 365.25;

    public static Stats compute(List<Quote> quotes) {
        if (quotes.size() < 2) {
            throw new IllegalArgumentException("Za mało notowań, żeby policzyć statystyki.");
        }
        Quote first = quotes.get(0);
        Quote last = quotes.get(quotes.size() - 1);
        double years = ChronoUnit.DAYS.between(first.day(), last.day()) / DAYS_PER_YEAR;
        if (years <= 0) {
            throw new IllegalArgumentException("Za krótka historia, żeby policzyć statystyki.");
        }

        List<Window> windows = new ArrayList<>();
        for (int n : WINDOWS) {
            LocalDate target = last.day().minusYears(n);
            Quote start = quotes.stream().filter(q -> !q.day().isBefore(target)).findFirst().orElse(null);
            // The history must really reach back that far (a few days of slack for holidays).
            if (start != null && ChronoUnit.DAYS.between(target, start.day()) <= 7 && !start.day().isAfter(last.day())) {
                windows.add(new Window(n, cagr(start, last)));
            }
        }
        return new Stats(first.day(), last.day(), round(years), quotes.size(), cagr(first, last),
                volatility(quotes), maxDrawdown(quotes), windows);
    }

    private static BigDecimal cagr(Quote from, Quote to) {
        double years = ChronoUnit.DAYS.between(from.day(), to.day()) / DAYS_PER_YEAR;
        if (years <= 0) {
            return null;
        }
        double ratio = to.price().doubleValue() / from.price().doubleValue();
        return round(StrictMath.pow(ratio, 1 / years) - 1);
    }

    private static BigDecimal volatility(List<Quote> quotes) {
        List<Double> monthEnds = new ArrayList<>();
        for (int i = 0; i < quotes.size(); i++) {
            boolean ends = i == quotes.size() - 1
                    || !YearMonth.from(quotes.get(i + 1).day()).equals(YearMonth.from(quotes.get(i).day()));
            if (ends) {
                monthEnds.add(quotes.get(i).price().doubleValue());
            }
        }
        if (monthEnds.size() < 13) {
            return null;
        }
        List<Double> returns = new ArrayList<>();
        for (int i = 1; i < monthEnds.size(); i++) {
            returns.add(monthEnds.get(i) / monthEnds.get(i - 1) - 1);
        }
        double mean = returns.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double variance = returns.stream().mapToDouble(r -> (r - mean) * (r - mean)).sum() / (returns.size() - 1);
        return round(StrictMath.sqrt(variance) * StrictMath.sqrt(12));
    }

    private static BigDecimal maxDrawdown(List<Quote> quotes) {
        double peak = quotes.get(0).price().doubleValue();
        double worst = 0;
        for (Quote quote : quotes) {
            double price = quote.price().doubleValue();
            peak = Math.max(peak, price);
            worst = Math.min(worst, price / peak - 1);
        }
        return round(worst);
    }

    private static BigDecimal round(double value) {
        return BigDecimal.valueOf(value).setScale(6, Rounding.MODE);
    }
}