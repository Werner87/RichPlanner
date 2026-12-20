package pl.richplanner.app;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Supplier;
import pl.richplanner.domain.Rounding;
import pl.richplanner.domain.simulation.GoalFinder;
import pl.richplanner.domain.simulation.MonthlyPoint;
import pl.richplanner.domain.simulation.SimulationEngine;
import pl.richplanner.domain.simulation.SimulationParams;
import pl.richplanner.domain.simulation.SimulationResult;
import pl.richplanner.domain.simulation.ValueBasis;
import pl.richplanner.domain.tax.TaxModel;

/**
 * Compares a plan with what really happened. The plan is simulated from the real valuation of a past import;
 * every later import is a real point to compare with. Read only: nothing is stored or changed.
 * Invalid input raises {@link IllegalArgumentException} with a message fit to show to the user.
 */
public final class PlanVsActualService {

    private static final double DAYS_PER_MONTH = 30.4375;
    private static final int EXTRA_MONTHS = 120;

    private final Supplier<PortfolioHistory> history;
    private final Supplier<CapitalHistory> capitalHistory;
    private final SimulationEngine engine = new SimulationEngine();

    public PlanVsActualService(PortfolioService portfolio) {
        this(portfolio::history, portfolio::capitalHistory);
    }

    /** For tests: the real data can be supplied directly. */
    PlanVsActualService(Supplier<PortfolioHistory> history, Supplier<CapitalHistory> capitalHistory) {
        this.history = history;
        this.capitalHistory = capitalHistory;
    }

    public PlanVsActualResponse run(PlanVsActualRequest r) {
        BigDecimal contribution = r.monthlyContribution() == null ? BigDecimal.ZERO : r.monthlyContribution();
        if (contribution.signum() < 0) {
            throw new IllegalArgumentException("Miesięczna wpłata nie może być ujemna.");
        }
        BigDecimal growth = r.contributionGrowth() == null ? BigDecimal.ZERO : r.contributionGrowth();
        if (growth.compareTo(new BigDecimal("-0.5")) < 0 || growth.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("Roczna indeksacja wpłat musi mieścić się w zakresie od -50% do 100%.");
        }
        if (r.annualReturn() == null || r.annualReturn().compareTo(new BigDecimal("-0.9")) < 0
                || r.annualReturn().compareTo(BigDecimal.TEN) > 0) {
            throw new IllegalArgumentException("Podaj stopę zwrotu planu.");
        }
        BigDecimal fee = r.annualFee() == null ? BigDecimal.ZERO : r.annualFee();
        if (fee.signum() < 0 || fee.compareTo(new BigDecimal("0.5")) > 0) {
            throw new IllegalArgumentException("Roczne koszty muszą mieścić się w zakresie 0–50%.");
        }

        List<String> notes = new ArrayList<>();
        TreeMap<LocalDate, BigDecimal> values = actualValues(r.accountId(), notes);
        if (values.size() < 2) {
            throw new IllegalArgumentException("Do porównania potrzebne są co najmniej dwa raporty z różnych dni "
                    + (r.accountId() == null ? "(dla wszystkich kont razem w tym samym dniu)" : "tego konta")
                    + ". Zaimportuj kolejny raport.");
        }
        List<LocalDate> bases = new ArrayList<>(values.keySet());
        bases.remove(bases.size() - 1);
        LocalDate baseDate = r.baselineDate() == null ? values.firstKey() : r.baselineDate();
        if (!values.containsKey(baseDate) || baseDate.equals(values.lastKey())) {
            throw new IllegalArgumentException("Punkt startowy musi być datą importu, po której jest jeszcze późniejszy raport.");
        }
        BigDecimal start = values.get(baseDate);
        if (start.signum() <= 0) {
            throw new IllegalArgumentException("Wartość w punkcie startowym wynosi zero, więc plan nie ma od czego rosnąć. Wybierz późniejszą datę.");
        }

        TreeMap<LocalDate, BigDecimal> capital = capitalByDay(r.accountId());
        BigDecimal capitalAtBase = capitalAt(capital, baseDate);
        int lastMonths = months(baseDate, values.lastKey());
        int horizon = Math.min(SimulationParams.MAX_HORIZON_MONTHS, lastMonths + EXTRA_MONTHS);
        SimulationResult plan = engine.run(new SimulationParams(start, start, contribution, growth, r.annualReturn(),
                BigDecimal.ZERO, fee, horizon, baseDate, TaxModel.NONE));

        List<PlanVsActualResponse.Comparison> points = new ArrayList<>();
        for (Map.Entry<LocalDate, BigDecimal> entry : values.tailMap(baseDate, false).entrySet()) {
            points.add(compare(entry.getKey(), entry.getValue(), baseDate, plan, capital, capitalAtBase, contribution, start));
        }
        notes.add("Plan startuje od rzeczywistej wartości z dnia " + baseDate + " i rośnie według podanych założeń. "
                + "Punkty rzeczywiste to tylko daty importów, pomiędzy nimi niczego nie dorysowuję.");
        notes.add("Wartości są nominalne i brutto (przed podatkiem), tak jak w raportach.");
        if (r.accountId() == null) {
            notes.add("Wszystkie konta razem: liczą się tylko dni, w których zaimportowano raport każdego konta.");
        }
        return new PlanVsActualResponse(new PlanVsActualResponse.Baseline(baseDate, start), points,
                points.get(points.size() - 1), bases, notes);
    }

    private PlanVsActualResponse.Comparison compare(
            LocalDate date,
            BigDecimal actual,
            LocalDate baseDate,
            SimulationResult plan,
            TreeMap<LocalDate, BigDecimal> capital,
            BigDecimal capitalAtBase,
            BigDecimal contribution,
            BigDecimal start) {
        int months = Math.min(months(baseDate, date), plan.points().size() - 1);
        MonthlyPoint planned = plan.pointAt(months);
        BigDecimal plannedValue = Rounding.money(planned.nominalValue());
        BigDecimal difference = Rounding.money(actual.subtract(plannedValue));
        BigDecimal ratio = plannedValue.signum() == 0 ? null : difference.divide(plannedValue, 6, Rounding.MODE);
        Optional<MonthlyPoint> reaching = GoalFinder.firstReaching(plan, actual, ValueBasis.NOMINAL);
        Integer monthsAhead = reaching.map(p -> actual.compareTo(plannedValue) >= 0 ? p.month() - months : -(months - p.month())).orElse(null);
        BigDecimal actualContributions = Rounding.money(capitalAt(capital, date).subtract(capitalAtBase));
        BigDecimal plannedContributions = Rounding.money(planned.cumulativeContributions());
        BigDecimal marketEffect = Rounding.money(difference.subtract(actualContributions.subtract(plannedContributions)));
        return new PlanVsActualResponse.Comparison(date, months, Rounding.money(actual), plannedValue, difference, ratio,
                monthsAhead, actualContributions, plannedContributions, marketEffect);
    }

    private static int months(LocalDate from, LocalDate to) {
        return (int) Math.round(ChronoUnit.DAYS.between(from, to) / DAYS_PER_MONTH);
    }

    /** Real valuations per day: one account's, or the sum over days on which every account has an import. */
    private TreeMap<LocalDate, BigDecimal> actualValues(Long accountId, List<String> notes) {
        List<PortfolioHistory.AccountSeries> all = history.get().accounts();
        List<PortfolioHistory.AccountSeries> chosen = accountId == null
                ? all
                : all.stream().filter(a -> a.accountId() == accountId).toList();
        if (accountId != null && chosen.isEmpty()) {
            throw new IllegalArgumentException("Nie znaleziono wybranego konta.");
        }
        if (chosen.isEmpty()) {
            throw new IllegalArgumentException("Brak zaimportowanego portfela. Zaimportuj raport.");
        }
        List<TreeMap<LocalDate, BigDecimal>> perAccount = new ArrayList<>();
        for (PortfolioHistory.AccountSeries series : chosen) {
            TreeMap<LocalDate, BigDecimal> byDay = new TreeMap<>();
            for (PortfolioHistory.Point point : series.points()) {
                // The latest import of a day wins, so the value shown is the last known one for that day.
                byDay.put(point.asOf().atZone(ZoneOffset.UTC).toLocalDate(), point.netWorth());
            }
            perAccount.add(byDay);
        }
        TreeMap<LocalDate, BigDecimal> sum = new TreeMap<>();
        for (LocalDate day : perAccount.get(0).keySet()) {
            BigDecimal total = BigDecimal.ZERO;
            boolean everywhere = true;
            for (TreeMap<LocalDate, BigDecimal> byDay : perAccount) {
                BigDecimal value = byDay.get(day);
                if (value == null) {
                    everywhere = false;
                    break;
                }
                total = total.add(value);
            }
            if (everywhere) {
                sum.put(day, total);
            }
        }
        if (perAccount.size() > 1) {
            int skipped = perAccount.stream().mapToInt(TreeMap::size).max().orElse(0) - sum.size();
            if (skipped > 0) {
                notes.add("Pominięto dni, w których nie ma raportu każdego z kont (" + skipped + "), bo nie da się ich uczciwie zsumować.");
            }
        }
        return sum;
    }

    /** Paid-in capital per day: one account's (with transfers), or all accounts' external flows. */
    private TreeMap<LocalDate, BigDecimal> capitalByDay(Long accountId) {
        TreeMap<LocalDate, BigDecimal> result = new TreeMap<>();
        List<CapitalHistory.AccountCapital> accounts = capitalHistory.get().accounts().stream()
                .filter(a -> accountId == null || a.accountId() == accountId)
                .toList();
        TreeMap<LocalDate, BigDecimal> days = new TreeMap<>();
        for (CapitalHistory.AccountCapital account : accounts) {
            for (CapitalHistory.Point point : account.points()) {
                days.put(point.date(), BigDecimal.ZERO);
            }
        }
        for (LocalDate day : days.keySet()) {
            BigDecimal total = BigDecimal.ZERO;
            for (CapitalHistory.AccountCapital account : accounts) {
                CapitalHistory.Point last = null;
                for (CapitalHistory.Point point : account.points()) {
                    if (point.date().isAfter(day)) {
                        break;
                    }
                    last = point;
                }
                if (last != null) {
                    total = total.add(accountId == null ? last.capital() : last.capital().add(last.transfers()));
                }
            }
            result.put(day, total);
        }
        return result;
    }

    private static BigDecimal capitalAt(TreeMap<LocalDate, BigDecimal> capital, LocalDate date) {
        Map.Entry<LocalDate, BigDecimal> entry = capital.floorEntry(date);
        return entry == null ? BigDecimal.ZERO : entry.getValue();
    }
}