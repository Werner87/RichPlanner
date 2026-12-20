package pl.richplanner.domain.market;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import pl.richplanner.domain.Rounding;
import pl.richplanner.domain.market.PriceConversion.Quote;
import pl.richplanner.domain.tax.TaxCalculator;

/**
 * "What would have happened" on real prices. On the first trading day of every month the contribution
 * buys units at that day's close (adjusted for dividends, i.e. total return, in zloty). Nothing here
 * is a forecast: inflation is the user's assumption applied to the real figures, not history.
 */
public final class Backtester {

    private Backtester() {}

    /**
     * @param from          first day considered (null = the first available)
     * @param to            last day considered (null = the last available)
     * @param initialAmount lump sum bought on the first trading day, on top of the first monthly contribution
     */
    public record Params(
            LocalDate from,
            LocalDate to,
            BigDecimal initialAmount,
            BigDecimal monthlyContribution,
            BigDecimal taxRate,
            BigDecimal annualInflation) {

        public Params {
            Objects.requireNonNull(initialAmount, "initialAmount");
            Objects.requireNonNull(monthlyContribution, "monthlyContribution");
            Objects.requireNonNull(taxRate, "taxRate");
            Objects.requireNonNull(annualInflation, "annualInflation");
            if (initialAmount.signum() < 0 || monthlyContribution.signum() < 0) {
                throw new IllegalArgumentException("Kwoty nie mogą być ujemne.");
            }
            if (initialAmount.signum() == 0 && monthlyContribution.signum() == 0) {
                throw new IllegalArgumentException("Podaj kwotę początkową albo wpłatę miesięczną.");
            }
            if (taxRate.signum() < 0 || taxRate.compareTo(BigDecimal.ONE) > 0) {
                throw new IllegalArgumentException("Stawka podatku musi mieścić się w zakresie 0–100%.");
            }
            if (annualInflation.compareTo(new BigDecimal("-0.5")) < 0 || annualInflation.compareTo(BigDecimal.ONE) > 0) {
                throw new IllegalArgumentException("Inflacja poza dopuszczalnym zakresem.");
            }
            if (from != null && to != null && from.isAfter(to)) {
                throw new IllegalArgumentException("Data początkowa jest późniejsza niż końcowa.");
            }
        }
    }

    /** State at the end of a month (the last trading day in it). */
    public record Point(
            LocalDate date,
            BigDecimal invested,
            BigDecimal value,
            BigDecimal gain,
            BigDecimal tax,
            BigDecimal netValue,
            BigDecimal netRealValue) {}

    /**
     * @param annualizedReturn money-weighted yearly return before tax (XIRR), null when it cannot be found
     */
    public record Result(
            LocalDate firstDate,
            LocalDate lastDate,
            List<Point> points,
            BigDecimal totalInvested,
            BigDecimal finalValue,
            BigDecimal gain,
            BigDecimal tax,
            BigDecimal netValue,
            BigDecimal netRealValue,
            BigDecimal annualizedReturn,
            List<String> notes) {}

    public static Result run(List<Quote> allQuotes, Params params) {
        List<Quote> quotes = allQuotes.stream()
                .filter(q -> params.from() == null || !q.day().isBefore(params.from()))
                .filter(q -> params.to() == null || !q.day().isAfter(params.to()))
                .toList();
        if (quotes.isEmpty()) {
            throw new IllegalArgumentException("Brak notowań w wybranym okresie.");
        }
        List<String> notes = new ArrayList<>();
        LocalDate first = quotes.get(0).day();
        if (params.from() != null && ChronoUnit.DAYS.between(params.from(), first) > 7) {
            notes.add("Dane zaczynają się dopiero od " + first + ", więc test zaczyna od tej daty.");
        }

        BigDecimal units = BigDecimal.ZERO;
        BigDecimal invested = Rounding.money(BigDecimal.ZERO);
        List<LocalDate> flowDates = new ArrayList<>();
        List<BigDecimal> flows = new ArrayList<>();
        List<Point> points = new ArrayList<>();
        YearMonth boughtMonth = null;

        for (int i = 0; i < quotes.size(); i++) {
            Quote quote = quotes.get(i);
            YearMonth month = YearMonth.from(quote.day());
            if (!month.equals(boughtMonth)) {
                BigDecimal amount = params.monthlyContribution();
                if (boughtMonth == null) {
                    amount = amount.add(params.initialAmount());
                }
                boughtMonth = month;
                if (amount.signum() > 0) {
                    amount = Rounding.money(amount);
                    units = units.add(amount.divide(quote.price(), Rounding.INTERNAL_SCALE, Rounding.MODE));
                    invested = invested.add(amount);
                    flowDates.add(quote.day());
                    flows.add(amount.negate());
                }
            }
            boolean monthEnds = i == quotes.size() - 1 || !YearMonth.from(quotes.get(i + 1).day()).equals(month);
            if (monthEnds) {
                points.add(point(quote, units, invested, params, first));
            }
        }

        Point last = points.get(points.size() - 1);
        flowDates.add(last.date());
        flows.add(last.value());
        return new Result(first, last.date(), points, last.invested(), last.value(), last.gain(), last.tax(),
                last.netValue(), last.netRealValue(), annualizedReturn(flowDates, flows), notes);
    }

    private static Point point(Quote quote, BigDecimal units, BigDecimal invested, Params params, LocalDate first) {
        BigDecimal value = Rounding.money(units.multiply(quote.price()));
        BigDecimal tax = TaxCalculator.fullLiquidationTax(value, invested, params.taxRate());
        BigDecimal net = value.subtract(tax);
        long days = ChronoUnit.DAYS.between(first, quote.day());
        BigDecimal deflator = params.annualInflation().signum() == 0
                ? BigDecimal.ONE
                : Rounding.internal(BigDecimal.valueOf(
                        StrictMath.pow(BigDecimal.ONE.add(params.annualInflation()).doubleValue(), days / 365.0)));
        BigDecimal netReal = Rounding.money(net.divide(deflator, Rounding.INTERNAL_SCALE, Rounding.MODE));
        return new Point(quote.day(), invested, value, value.subtract(invested), tax, net, netReal);
    }

    /**
     * Yearly rate that makes the dated cash flows add up to zero (XIRR), by bisection. This is a statistic,
     * not money, so it is computed in double and rounded to six places.
     */
    static BigDecimal annualizedReturn(List<LocalDate> dates, List<BigDecimal> flows) {
        LocalDate start = dates.get(0);
        double low = -0.9999;
        double high = 100;
        double fLow = npv(dates, flows, start, low);
        double fHigh = npv(dates, flows, start, high);
        if (Double.isNaN(fLow) || Double.isNaN(fHigh) || fLow * fHigh > 0) {
            return null;
        }
        for (int i = 0; i < 200; i++) {
            double mid = (low + high) / 2;
            double fMid = npv(dates, flows, start, mid);
            if (fLow * fMid <= 0) {
                high = mid;
            } else {
                low = mid;
                fLow = fMid;
            }
        }
        return BigDecimal.valueOf((low + high) / 2).setScale(6, Rounding.MODE);
    }

    private static double npv(List<LocalDate> dates, List<BigDecimal> flows, LocalDate start, double rate) {
        double sum = 0;
        for (int i = 0; i < flows.size(); i++) {
            double years = ChronoUnit.DAYS.between(start, dates.get(i)) / 365.0;
            sum += flows.get(i).doubleValue() / StrictMath.pow(1 + rate, years);
        }
        return sum;
    }
}