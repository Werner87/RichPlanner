package pl.richplanner.app;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import pl.richplanner.domain.Rounding;
import pl.richplanner.domain.fi.FiPlanner;
import pl.richplanner.domain.scenario.StartMode;
import pl.richplanner.domain.simulation.MonthlyPoint;
import pl.richplanner.domain.simulation.SimulationResult;

/**
 * Financial-independence forecast. It only reads the real portfolio (for the starting capital) and writes
 * nothing. The maths lives in {@link FiPlanner}; this class validates inputs and presents the results.
 * Invalid input raises {@link IllegalArgumentException} with a message fit to show to the user.
 */
public final class FiService {

    private static final BigDecimal TEN_PERCENT = new BigDecimal("0.10");
    private static final BigDecimal ONE_POINT = new BigDecimal("0.01");
    private static final BigDecimal EXTRA_CONTRIBUTION = new BigDecimal("500");

    private final PortfolioService portfolio;
    private final Clock clock;
    private final FiPlanner planner = new FiPlanner();

    public FiService(PortfolioService portfolio, Clock clock) {
        this.portfolio = portfolio;
        this.clock = clock;
    }

    public FiResponse run(FiRequest r) {
        List<String> notes = new ArrayList<>();
        if (r.startMode() == null) {
            throw new IllegalArgumentException("Wybierz, skąd bierzemy kapitał początkowy.");
        }
        BigDecimal expenses = positive(r.monthlyExpenses(), "Miesięczne wydatki");
        BigDecimal withdrawalRate = r.withdrawalRate();
        if (withdrawalRate == null || withdrawalRate.compareTo(new BigDecimal("0.01")) < 0
                || withdrawalRate.compareTo(TEN_PERCENT) > 0) {
            throw new IllegalArgumentException("Stopa bezpiecznej wypłaty musi mieścić się w zakresie 1–10%.");
        }
        BigDecimal taxRate = fraction(r.taxRate(), "Stawka podatku", BigDecimal.ZERO);
        BigDecimal gainShare = fraction(r.gainShare(), "Udział zysku w wypłacie", new BigDecimal("0.5"));
        if (taxRate.multiply(gainShare).compareTo(new BigDecimal("0.9")) >= 0) {
            throw new IllegalArgumentException("Podatek od wypłat jest zbyt wysoki, żeby policzyć kwotę niezależności.");
        }
        BigDecimal contribution = nonNegative(r.monthlyContribution(), "Miesięczna wpłata");
        BigDecimal growth = r.contributionGrowth() == null ? BigDecimal.ZERO : r.contributionGrowth();
        if (growth.compareTo(new BigDecimal("-0.5")) < 0 || growth.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("Roczna indeksacja wpłat musi mieścić się w zakresie od -50% do 100%.");
        }
        BigDecimal annualReturn = rate(r.annualReturn(), "Stopa zwrotu");
        BigDecimal inflation = rate(r.annualInflation(), "Inflacja");
        BigDecimal fee = r.annualFee() == null ? BigDecimal.ZERO : r.annualFee();
        if (fee.signum() < 0 || fee.compareTo(new BigDecimal("0.5")) > 0) {
            throw new IllegalArgumentException("Roczne koszty muszą mieścić się w zakresie 0–50%.");
        }
        int years = r.horizonYears() == null ? 40 : r.horizonYears();
        if (years < 1 || years > 100) {
            throw new IllegalArgumentException("Horyzont musi mieścić się w przedziale od 1 do 100 lat.");
        }
        Integer age = r.currentAge();
        if (age != null && (age < 14 || age > 100)) {
            throw new IllegalArgumentException("Wiek musi mieścić się w przedziale od 14 do 100 lat.");
        }
        Integer targetYears = r.targetYears();
        if (targetYears != null && (targetYears < 1 || targetYears > years)) {
            throw new IllegalArgumentException("Cel w latach musi mieścić się między 1 rokiem a horyzontem (" + years + " lat).");
        }
        BigDecimal lean = r.leanShare() == null ? new BigDecimal("0.7") : r.leanShare();
        BigDecimal fat = r.fatShare() == null ? new BigDecimal("1.3") : r.fatShare();
        if (lean.compareTo(new BigDecimal("0.1")) < 0 || lean.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("Wariant oszczędny musi stanowić od 10% do 100% wydatków.");
        }
        if (fat.compareTo(BigDecimal.ONE) < 0 || fat.compareTo(new BigDecimal("3")) > 0) {
            throw new IllegalArgumentException("Wariant komfortowy musi stanowić od 100% do 300% wydatków.");
        }

        LocalDate[] startDate = new LocalDate[1];
        BigDecimal capital = startCapital(r, notes, startDate);
        FiPlanner.Assumptions assumptions =
                new FiPlanner.Assumptions(capital, contribution, growth, annualReturn, inflation, fee, startDate[0]);
        int months = years * 12;
        SimulationResult path = planner.path(assumptions, months);

        List<FiResponse.Variant> variants = new ArrayList<>();
        variants.add(variant("LEAN", expenses.multiply(lean), withdrawalRate, taxRate, gainShare, assumptions, path, age, targetYears));
        variants.add(variant("STANDARD", expenses, withdrawalRate, taxRate, gainShare, assumptions, path, age, targetYears));
        variants.add(variant("FAT", expenses.multiply(fat), withdrawalRate, taxRate, gainShare, assumptions, path, age, targetYears));
        FiResponse.Variant standard = variants.get(1);

        FiResponse.Target target = null;
        if (targetYears != null) {
            Optional<BigDecimal> required =
                    planner.requiredContribution(assumptions, standard.fiNumber(), targetYears * 12);
            target = required
                    .map(value -> new FiResponse.Target(targetYears, true, value, contribution,
                            value.subtract(contribution).max(BigDecimal.ZERO)))
                    .orElseGet(() -> new FiResponse.Target(targetYears, false, null, contribution, null));
        }

        List<FiResponse.Lever> levers = levers(assumptions, path, standard, expenses, withdrawalRate, taxRate, gainShare, months);
        List<FiResponse.PathPoint> points = path.points().stream()
                .map(p -> new FiResponse.PathPoint(p.month(), p.date(), p.realValue(), p.nominalValue()))
                .toList();

        notes.add("Wszystkie kwoty są w dzisiejszych cenach. Kwota niezależności to roczne wydatki podzielone przez stopę "
                + "bezpiecznej wypłaty, powiększone o podatek od wypłat. Porównuję ją z wartością portfela w dzisiejszych "
                + "cenach (realną, brutto), więc inflacja jest odjęta tylko raz.");
        notes.add("Stopa wypłaty to założenie, nie gwarancja. Nie modeluję kolejności stóp zwrotu ani wyczerpywania kapitału. "
                + "To narzędzie edukacyjne, a nie porada finansowa ani podatkowa.");
        return new FiResponse(new FiResponse.Start(r.startMode(), startDate[0], capital), variants, target, levers, points, notes);
    }

    private BigDecimal startCapital(FiRequest r, List<String> notes, LocalDate[] startDate) {
        if (r.startMode() == StartMode.MANUAL) {
            if (r.capital() == null || r.capital().signum() < 0) {
                throw new IllegalArgumentException("Podaj kapitał początkowy (zero lub więcej).");
            }
            startDate[0] = LocalDate.now(clock);
            return Rounding.money(r.capital());
        }
        PortfolioOverview overview = portfolio.overview();
        if (overview.accounts().isEmpty()) {
            throw new IllegalArgumentException(
                    "Brak zaimportowanego portfela. Zaimportuj raport albo wpisz kapitał ręcznie.");
        }
        startDate[0] = overview.totals().oldestAsOf() == null
                ? LocalDate.now(clock)
                : overview.totals().oldestAsOf().atZone(ZoneOffset.UTC).toLocalDate();
        notes.add("Start z rzeczywistego portfela (wartość majątku wszystkich kont z dnia " + startDate[0]
                + "). Portfel nie jest zmieniany.");
        if (overview.totals().transfersImbalance().signum() != 0) {
            notes.add("Przelewy między kontami nie sumują się do zera, więc brakuje raportu któregoś konta i kapitał może być niepełny.");
        }
        return overview.totals().netWorth();
    }

    private FiResponse.Variant variant(
            String name,
            BigDecimal monthlyExpenses,
            BigDecimal withdrawalRate,
            BigDecimal taxRate,
            BigDecimal gainShare,
            FiPlanner.Assumptions a,
            SimulationResult path,
            Integer age,
            Integer targetYears) {
        BigDecimal spending = Rounding.money(monthlyExpenses);
        BigDecimal fi = FiPlanner.fiNumber(spending, withdrawalRate, taxRate, gainShare);
        BigDecimal gross = FiPlanner.annualGrossWithdrawal(spending, taxRate, gainShare);
        BigDecimal tax = FiPlanner.annualTax(spending, taxRate, gainShare);
        BigDecimal progress = a.capital().divide(fi, 6, Rounding.MODE);
        Optional<MonthlyPoint> reached = FiPlanner.reached(path, fi);
        Integer months = reached.map(MonthlyPoint::month).orElse(null);
        BigDecimal years = months == null ? null : BigDecimal.valueOf(months).divide(BigDecimal.valueOf(12), 1, Rounding.MODE);
        Integer ageAtFi = age == null || months == null ? null : age + (int) Math.round(months / 12.0);
        BigDecimal coast = null;
        Boolean coastReached = null;
        if (targetYears != null) {
            coast = planner.coastNumber(a, fi, targetYears * 12);
            coastReached = a.capital().compareTo(coast) >= 0;
        }
        return new FiResponse.Variant(name, spending, fi, gross, tax, Rounding.money(gross.subtract(tax)), progress,
                fi.subtract(a.capital()).max(BigDecimal.ZERO), months != null && months == 0, months,
                reached.map(MonthlyPoint::date).orElse(null), years, ageAtFi, coast, coastReached);
    }

    private List<FiResponse.Lever> levers(
            FiPlanner.Assumptions a,
            SimulationResult path,
            FiResponse.Variant standard,
            BigDecimal expenses,
            BigDecimal withdrawalRate,
            BigDecimal taxRate,
            BigDecimal gainShare,
            int months) {
        Integer base = standard.months();
        List<FiResponse.Lever> levers = new ArrayList<>();

        BigDecimal lowerExpenses = Rounding.money(expenses.multiply(BigDecimal.ONE.subtract(TEN_PERCENT)));
        levers.add(lever("Wydatki niższe o 10%", months(path, FiPlanner.fiNumber(lowerExpenses, withdrawalRate, taxRate, gainShare)), base));

        if (a.monthlyContribution().signum() > 0) {
            BigDecimal higher = Rounding.money(a.monthlyContribution().multiply(BigDecimal.ONE.add(TEN_PERCENT)));
            levers.add(lever("Wpłata miesięczna o 10% wyższa",
                    months(planner.path(a.withMonthlyContribution(higher), months), standard.fiNumber()), base));
        }
        levers.add(lever("Wpłata miesięczna wyższa o " + EXTRA_CONTRIBUTION.toPlainString() + " zł",
                months(planner.path(a.withMonthlyContribution(a.monthlyContribution().add(EXTRA_CONTRIBUTION)), months),
                        standard.fiNumber()), base));
        levers.add(lever("Stopa zwrotu o 1 pkt proc. wyższa",
                months(planner.path(a.withAnnualReturn(a.annualReturn().add(ONE_POINT)), months), standard.fiNumber()), base));
        if (a.annualReturn().subtract(ONE_POINT).compareTo(BigDecimal.ONE.negate()) > 0) {
            levers.add(lever("Stopa zwrotu o 1 pkt proc. niższa",
                    months(planner.path(a.withAnnualReturn(a.annualReturn().subtract(ONE_POINT)), months), standard.fiNumber()), base));
        }
        return levers;
    }

    private static Integer months(SimulationResult path, BigDecimal target) {
        return FiPlanner.reached(path, target).map(MonthlyPoint::month).orElse(null);
    }

    private static FiResponse.Lever lever(String label, Integer months, Integer base) {
        return new FiResponse.Lever(label, months, months == null || base == null ? null : months - base);
    }

    private static BigDecimal positive(BigDecimal value, String label) {
        if (value == null || value.signum() <= 0) {
            throw new IllegalArgumentException(label + ": podaj kwotę większą od zera.");
        }
        return value;
    }

    private static BigDecimal nonNegative(BigDecimal value, String label) {
        BigDecimal amount = value == null ? BigDecimal.ZERO : value;
        if (amount.signum() < 0) {
            throw new IllegalArgumentException(label + " nie może być ujemna.");
        }
        return amount;
    }

    private static BigDecimal fraction(BigDecimal value, String label, BigDecimal fallback) {
        BigDecimal result = value == null ? fallback : value;
        if (result.signum() < 0 || result.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException(label + " musi mieścić się w zakresie 0–100%.");
        }
        return result;
    }

    private static BigDecimal rate(BigDecimal value, String label) {
        if (value == null) {
            throw new IllegalArgumentException(label + ": podaj wartość.");
        }
        if (value.compareTo(new BigDecimal("-0.9")) < 0 || value.compareTo(BigDecimal.TEN) > 0) {
            throw new IllegalArgumentException(label + ": wartość poza dopuszczalnym zakresem.");
        }
        return value;
    }
}
