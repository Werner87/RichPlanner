package pl.richplanner.app;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import pl.richplanner.app.PortfolioOverview.AccountView;
import pl.richplanner.app.SimulationRequest.AccountSettings;
import pl.richplanner.app.SimulationResponse.Goal;
import pl.richplanner.app.SimulationResponse.PartResult;
import pl.richplanner.app.SimulationResponse.Scenario;
import pl.richplanner.app.SimulationResponse.SensitivityItem;
import pl.richplanner.app.SimulationResponse.Start;
import pl.richplanner.app.SimulationResponse.StartPart;
import pl.richplanner.domain.Rounding;
import pl.richplanner.domain.scenario.StartMode;
import pl.richplanner.domain.simulation.AppliedEvent;
import pl.richplanner.domain.simulation.LifeEvent;
import pl.richplanner.domain.simulation.MonthlyPoint;
import pl.richplanner.domain.simulation.ReturnScenarios;
import pl.richplanner.domain.simulation.SimulationEngine;
import pl.richplanner.domain.simulation.SimulationParams;
import pl.richplanner.domain.simulation.SimulationResult;
import pl.richplanner.domain.simulation.ValueBasis;
import pl.richplanner.domain.tax.IncomeCalculator;
import pl.richplanner.domain.tax.IncomeProjection;
import pl.richplanner.domain.tax.TaxCalculator;
import pl.richplanner.domain.tax.TaxModel;
import pl.richplanner.domain.tax.WithdrawalResult;

/**
 * Runs forecasts. It only reads the real portfolio (for the starting point) and never writes anything,
 * so a simulation cannot change real data. All financial logic lives in the domain classes; this class
 * validates the user's inputs, assembles them and presents the results.
 *
 * <p>Every account is simulated on its own, with its own contribution, tax and returns, because accounts
 * differ (an IKE has no tax on qualifying withdrawals, a regular account does). The total is the sum of
 * the accounts, month by month. Invalid input raises {@link IllegalArgumentException} with a message fit
 * to show to the user.
 */
public final class SimulationService {

    private static final BigDecimal ONE_PERCENT_POINT = new BigDecimal("0.01");
    private static final BigDecimal CONTRIBUTION_STEP = new BigDecimal("1.10");
    private static final List<String> THREE = List.of("CONSERVATIVE", "BASE", "OPTIMISTIC");

    private final PortfolioService portfolio;
    private final Clock clock;
    private final SimulationEngine engine = new SimulationEngine();

    public SimulationService(PortfolioService portfolio, Clock clock) {
        this.portfolio = portfolio;
        this.clock = clock;
    }

    /** One simulated pot: an account, or the capital typed in by the user. */
    private record Part(
            Long accountId,
            String name,
            BigDecimal capital,
            BigDecimal basis,
            BigDecimal contribution,
            BigDecimal tax,
            Map<String, BigDecimal> returns) {}

    public SimulationResponse run(SimulationRequest request) {
        List<String> notes = new ArrayList<>();
        if (request.startMode() == null) {
            throw new IllegalArgumentException("Wybierz, skąd bierzemy kapitał początkowy.");
        }
        boolean three = request.conservativeReturn() != null || request.optimisticReturn() != null;
        if (three && (request.conservativeReturn() == null || request.optimisticReturn() == null)) {
            throw new IllegalArgumentException("Podaj obie stopy: ostrożną i optymistyczną, albo żadną.");
        }
        List<String> names = three ? THREE : List.of("BASE");
        Context context = context(request);

        LocalDate[] startDate = new LocalDate[1];
        List<Part> parts = resolveParts(request, three, notes, startDate);
        Context ctx = context.withStart(startDate[0]).withEvents(resolveEvents(request, parts, startDate[0], context.months()));

        List<Scenario> scenarios = new ArrayList<>();
        for (String name : names) {
            scenarios.add(scenario(name, parts, ctx, request));
        }
        BigDecimal capital = sum(parts, Part::capital);
        BigDecimal basis = sum(parts, Part::basis);
        List<StartPart> startParts = parts.stream()
                .map(p -> new StartPart(p.accountId(), p.name(), p.capital(), p.basis(), p.contribution(), p.tax()))
                .toList();
        notes.addAll(eventNotes(parts, ctx));
        Start start = new Start(request.startMode(), startDate[0], capital, basis, startParts);
        return new SimulationResponse(start, scenarios, sensitivity(parts, ctx), notes);
    }

    /** Settings shared by every part. */
    private record Context(
            BigDecimal inflation, BigDecimal fee, BigDecimal indexation, int months, LocalDate start, List<EventAt> events) {
        Context withStart(LocalDate date) {
            return new Context(inflation, fee, indexation, months, date, events);
        }

        Context withEvents(List<EventAt> value) {
            return new Context(inflation, fee, indexation, months, start, value);
        }

        List<LifeEvent> eventsFor(Part part) {
            return events.stream().filter(e -> Objects.equals(e.accountId(), part.accountId())).map(EventAt::event).toList();
        }
    }

    /** A life event assigned to the account (or the typed-in capital, accountId null) it concerns. */
    private record EventAt(Long accountId, LifeEvent event) {}

    private Context context(SimulationRequest r) {
        BigDecimal inflation = rate(r.annualInflation(), "Inflacja");
        if (r.horizonMonths() == null || r.horizonMonths() < 1 || r.horizonMonths() > SimulationParams.MAX_HORIZON_MONTHS) {
            throw new IllegalArgumentException("Horyzont musi mieścić się w przedziale od 1 miesiąca do 100 lat.");
        }
        BigDecimal fee = orZero(r.annualFee());
        if (fee.signum() < 0 || fee.compareTo(new BigDecimal("0.5")) > 0) {
            throw new IllegalArgumentException("Roczne koszty muszą mieścić się w zakresie 0–50%.");
        }
        BigDecimal growth = orZero(r.annualContributionGrowth());
        if (growth.compareTo(new BigDecimal("-0.5")) < 0 || growth.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("Roczna indeksacja wpłat musi mieścić się w zakresie od -50% do 100%.");
        }
        rate(r.annualReturn(), "Stopa zwrotu");
        return new Context(inflation, fee, growth, r.horizonMonths(), null, List.of());
    }

    private List<Part> resolveParts(SimulationRequest request, boolean three, List<String> notes, LocalDate[] startDate) {
        BigDecimal defaultContribution = nonNegative(request.monthlyContribution(), "Miesięczna wpłata");
        BigDecimal defaultTax = taxRate(request.taxRate(), "Stawka podatku");

        if (request.startMode() == StartMode.MANUAL) {
            BigDecimal capital = request.initialCapital();
            if (capital == null || capital.signum() < 0) {
                throw new IllegalArgumentException("Podaj kapitał początkowy (zero lub więcej).");
            }
            BigDecimal basis = request.initialCostBasis() == null ? capital : request.initialCostBasis();
            if (basis.signum() < 0) {
                throw new IllegalArgumentException("Podstawa kosztowa nie może być ujemna.");
            }
            startDate[0] = startDate(request.startDate());
            return List.of(part(null, "Wpisany kapitał", capital, basis, defaultContribution, defaultTax,
                    null, request, three));
        }

        PortfolioOverview overview = portfolio.overview();
        List<AccountSettings> wanted = request.accounts() == null ? List.of() : request.accounts();
        List<AccountView> selected = overview.accounts().stream()
                .filter(a -> wanted.isEmpty() || wanted.stream().anyMatch(w -> Objects.equals(w.accountId(), a.id())))
                .toList();
        if (selected.isEmpty()) {
            throw new IllegalArgumentException(
                    "Brak zaimportowanego portfela dla wybranych kont. Zaimportuj raport albo wpisz kapitał ręcznie.");
        }
        startDate[0] = selected.stream()
                .map(AccountView::asOf)
                .filter(Objects::nonNull)
                .min(Comparator.naturalOrder())
                .map(asOf -> asOf.atZone(ZoneOffset.UTC).toLocalDate())
                .orElseGet(() -> LocalDate.now(clock));

        List<Part> parts = new ArrayList<>();
        for (AccountView account : selected) {
            AccountSettings own = wanted.stream()
                    .filter(w -> Objects.equals(w.accountId(), account.id()))
                    .findFirst()
                    .orElse(null);
            BigDecimal contribution = own == null || own.monthlyContribution() == null
                    ? defaultContribution
                    : nonNegative(own.monthlyContribution(), "Miesięczna wpłata (" + account.name() + ")");
            BigDecimal tax = own == null || own.taxRate() == null
                    ? defaultTax
                    : taxRate(own.taxRate(), "Stawka podatku (" + account.name() + ")");
            parts.add(part(account.id(), account.name(), account.netWorth(), account.capital().max(BigDecimal.ZERO),
                    contribution, tax, own, request, three));
        }

        notes.add("Start z rzeczywistego portfela, wycena z dnia " + startDate[0]
                + ". Portfel nie jest zmieniany. Każde konto liczę osobno, z własną wpłatą, podatkiem i stopą, a wynik łączny jest ich sumą.");
        notes.add("Podstawę podatkową przybliżam wpłaconym kapitałem konta. Rzeczywista podstawa to koszt zakupu "
                + "poszczególnych pozycji i może się różnić.");
        boolean all = selected.size() == overview.accounts().size();
        if (all && overview.totals().transfersImbalance().signum() != 0) {
            notes.add("Przelewy między kontami nie sumują się do zera, więc brakuje raportu któregoś konta. "
                    + "Kapitał początkowy i podstawa mogą być niepełne.");
        }
        long dates = selected.stream().map(AccountView::asOf).filter(Objects::nonNull).distinct().count();
        if (dates > 1) {
            notes.add("Raporty kont mają różne daty wyceny. Wszystkie konta startują od najwcześniejszej z nich.");
        }
        return parts;
    }

    private Part part(
            Long id, String name, BigDecimal capital, BigDecimal basis, BigDecimal contribution, BigDecimal tax,
            AccountSettings own, SimulationRequest request, boolean three) {
        BigDecimal base = rate(own != null && own.annualReturn() != null ? own.annualReturn() : request.annualReturn(),
                "Stopa bazowa (" + name + ")");
        BigDecimal low = null;
        BigDecimal high = null;
        if (three) {
            low = rate(own != null && own.conservativeReturn() != null ? own.conservativeReturn() : request.conservativeReturn(),
                    "Stopa ostrożna (" + name + ")");
            high = rate(own != null && own.optimisticReturn() != null ? own.optimisticReturn() : request.optimisticReturn(),
                    "Stopa optymistyczna (" + name + ")");
            try {
                new ReturnScenarios(low, base, high);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(
                        "Stopy muszą spełniać: ostrożna ≤ bazowa ≤ optymistyczna (" + name + ").");
            }
        }
        Map<String, BigDecimal> returns = new java.util.HashMap<>();
        returns.put("BASE", base);
        if (three) {
            returns.put("CONSERVATIVE", low);
            returns.put("OPTIMISTIC", high);
        }
        return new Part(id, name, capital, basis, contribution, tax, returns);
    }

    private SimulationResult runPart(Part part, BigDecimal annualReturn, BigDecimal contribution, Context ctx) {
        return engine.run(new SimulationParams(part.capital(), part.basis(), contribution, ctx.indexation(),
                annualReturn, ctx.inflation(), ctx.fee(), ctx.months(), ctx.start(), TaxModel.capitalGains(part.tax()),
                ctx.eventsFor(part)));
    }

    private List<EventAt> resolveEvents(SimulationRequest request, List<Part> parts, LocalDate start, int months) {
        List<SimulationRequest.EventRequest> raw = request.events() == null ? List.of() : request.events();
        if (raw.size() > SimulationParams.MAX_EVENTS) {
            throw new IllegalArgumentException("Wydarzeń życiowych może być najwyżej " + SimulationParams.MAX_EVENTS + ".");
        }
        List<EventAt> result = new ArrayList<>();
        for (SimulationRequest.EventRequest e : raw) {
            if (e == null || e.kind() == null) {
                throw new IllegalArgumentException("Wybierz rodzaj każdego wydarzenia.");
            }
            LocalDate date;
            try {
                date = LocalDate.parse(e.date() == null ? "" : e.date().strip());
            } catch (DateTimeException ex) {
                throw new IllegalArgumentException("Data wydarzenia musi mieć format RRRR-MM-DD.");
            }
            int month = (date.getYear() * 12 + date.getMonthValue()) - (start.getYear() * 12 + start.getMonthValue());
            if (month < 1 || month > months) {
                throw new IllegalArgumentException("Wydarzenie z datą " + date + " wypada poza symulacją (od "
                        + start.plusMonths(1).withDayOfMonth(1) + " do " + start.plusMonths(months) + ").");
            }
            Long account = null;
            if (request.startMode() == StartMode.PORTFOLIO) {
                if (e.accountId() == null) {
                    if (parts.size() != 1) {
                        throw new IllegalArgumentException("Wybierz konto, którego dotyczy wydarzenie z datą " + date + ".");
                    }
                    account = parts.get(0).accountId();
                } else {
                    account = e.accountId();
                    Long wanted = account;
                    if (parts.stream().noneMatch(p -> Objects.equals(p.accountId(), wanted))) {
                        throw new IllegalArgumentException("Wydarzenie z datą " + date + " dotyczy konta, którego nie ma w symulacji.");
                    }
                }
            }
            if (e.amount() == null) {
                throw new IllegalArgumentException("Podaj kwotę każdego wydarzenia.");
            }
            try {
                result.add(new EventAt(account, new LifeEvent(month, e.kind(), e.amount())));
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException(e.kind() == LifeEvent.Kind.CONTRIBUTION_CHANGE
                        ? "Nowa wpłata miesięczna nie może być ujemna."
                        : "Kwota wpłaty lub wypłaty jednorazowej musi być większa od zera.");
            }
        }
        return result;
    }

    /** One note per life event, from the base scenario: what the event did, including the tax on a withdrawal. */
    private List<String> eventNotes(List<Part> parts, Context ctx) {
        List<String> notes = new ArrayList<>();
        for (Part part : parts) {
            if (ctx.eventsFor(part).isEmpty()) {
                continue;
            }
            String where = parts.size() > 1 ? " (" + part.name() + ")" : "";
            SimulationResult result = runPart(part, part.returns().get("BASE"), part.contribution(), ctx);
            for (LifeEvent event : ctx.eventsFor(part)) {
                if (event.kind() == LifeEvent.Kind.CONTRIBUTION_CHANGE) {
                    notes.add("Od " + ctx.start().plusMonths(event.month()).toString().substring(0, 7) + " wpłata miesięczna wynosi "
                            + Rounding.money(event.amount()).toPlainString() + " zł" + where + ".");
                }
            }
            for (AppliedEvent applied : result.appliedEvents()) {
                String when = applied.date().toString().substring(0, 7);
                if (applied.kind() == LifeEvent.Kind.DEPOSIT) {
                    notes.add("Wpłata jednorazowa " + applied.applied().toPlainString() + " zł w " + when + where + ".");
                } else if (applied.kind() == LifeEvent.Kind.WITHDRAWAL) {
                    String text = "Wypłata jednorazowa " + applied.applied().toPlainString() + " zł w " + when + where
                            + ": podatek " + applied.tax().toPlainString() + " zł, do ręki "
                            + applied.applied().subtract(applied.tax()).toPlainString() + " zł.";
                    if (applied.applied().compareTo(applied.requested()) < 0) {
                        text += " Portfel miał wtedy mniej niż żądane " + applied.requested().toPlainString() + " zł.";
                    }
                    notes.add(text);
                }
            }
        }
        return notes;
    }

    private Scenario scenario(String name, List<Part> parts, Context ctx, SimulationRequest request) {
        List<SimulationResult> results = parts.stream()
                .map(p -> runPart(p, p.returns().get(name), p.contribution(), ctx))
                .toList();
        List<MonthlyPoint> total = total(results);
        MonthlyPoint end = total.get(total.size() - 1);

        Goal goal = null;
        if (request.goalAmount() != null) {
            if (request.goalAmount().signum() <= 0) {
                throw new IllegalArgumentException("Cel musi być kwotą większą od zera.");
            }
            ValueBasis basis = request.goalBasis() == null ? ValueBasis.NOMINAL : request.goalBasis();
            MonthlyPoint reached = total.stream()
                    .filter(p -> basis.valueOf(p).compareTo(request.goalAmount()) >= 0)
                    .findFirst()
                    .orElse(null);
            goal = new Goal(request.goalAmount(), basis, reached == null ? null : reached.month(),
                    reached == null ? null : reached.date());
        }

        BigDecimal withdrawalRate = request.withdrawalRate() == null ? null : checkedWithdrawalRate(request.withdrawalRate());
        BigDecimal oneOff = request.withdrawalAmount();
        if (oneOff != null) {
            if (oneOff.signum() < 0) {
                throw new IllegalArgumentException("Kwota wypłaty nie może być ujemna.");
            }
            if (oneOff.compareTo(end.nominalValue()) > 0) {
                throw new IllegalArgumentException("Kwota wypłaty przekracza wartość portfela na koniec symulacji.");
            }
        }

        // One-off withdrawal is split by each account's share of the final value; the last one takes the rounding.
        List<WithdrawalResult> withdrawals = new ArrayList<>();
        BigDecimal allocated = BigDecimal.ZERO;
        List<IncomeProjection> incomes = new ArrayList<>();
        List<PartResult> partResults = new ArrayList<>();
        for (int i = 0; i < results.size(); i++) {
            MonthlyPoint last = results.get(i).finalPoint();
            BigDecimal taxRate = parts.get(i).tax();
            IncomeProjection income = withdrawalRate == null
                    ? null
                    : IncomeCalculator.fromWithdrawalRate(last.nominalValue(), last.costBasis(), withdrawalRate, taxRate);
            WithdrawalResult withdrawal = null;
            if (oneOff != null) {
                BigDecimal share;
                if (i == results.size() - 1) {
                    share = Rounding.money(oneOff).subtract(allocated);
                } else if (end.nominalValue().signum() == 0) {
                    share = BigDecimal.ZERO;
                } else {
                    share = Rounding.money(oneOff.multiply(last.nominalValue())
                            .divide(end.nominalValue(), Rounding.INTERNAL_SCALE, Rounding.MODE));
                }
                allocated = allocated.add(share);
                withdrawal = TaxCalculator.withdrawal(share.min(last.nominalValue()), last.nominalValue(), last.costBasis(), taxRate);
            }
            incomes.add(income);
            if (withdrawal != null) {
                withdrawals.add(withdrawal);
            }
            partResults.add(new PartResult(parts.get(i).accountId(), parts.get(i).name(),
                    parts.get(i).returns().get(name), results.get(i).points(), income, withdrawal));
        }
        IncomeProjection income = withdrawalRate == null ? null : sumIncome(incomes);
        WithdrawalResult withdrawal = oneOff == null ? null : sumWithdrawals(withdrawals);

        BigDecimal first = parts.get(0).returns().get(name);
        BigDecimal commonReturn = parts.stream().allMatch(p -> p.returns().get(name).compareTo(first) == 0) ? first : null;
        return new Scenario(name, commonReturn, total, goal, income, withdrawal, partResults);
    }

    private static List<MonthlyPoint> total(List<SimulationResult> results) {
        int size = results.get(0).points().size();
        List<MonthlyPoint> total = new ArrayList<>(size);
        for (int month = 0; month < size; month++) {
            final int m = month;
            total.add(new MonthlyPoint(
                    m,
                    results.get(0).points().get(m).date(),
                    addAll(results, m, MonthlyPoint::contribution),
                    addAll(results, m, MonthlyPoint::cumulativeContributions),
                    addAll(results, m, MonthlyPoint::totalInvested),
                    addAll(results, m, MonthlyPoint::nominalValue),
                    addAll(results, m, MonthlyPoint::realValue),
                    addAll(results, m, MonthlyPoint::growth),
                    addAll(results, m, MonthlyPoint::costBasis),
                    addAll(results, m, MonthlyPoint::taxIfLiquidated),
                    addAll(results, m, MonthlyPoint::netValue),
                    addAll(results, m, MonthlyPoint::netRealValue)));
        }
        return total;
    }

    private static BigDecimal addAll(List<SimulationResult> results, int month, Function<MonthlyPoint, BigDecimal> field) {
        return results.stream().map(r -> field.apply(r.points().get(month))).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static IncomeProjection sumIncome(List<IncomeProjection> items) {
        return new IncomeProjection(
                items.stream().map(IncomeProjection::annualGross).reduce(BigDecimal.ZERO, BigDecimal::add),
                items.stream().map(IncomeProjection::annualTax).reduce(BigDecimal.ZERO, BigDecimal::add),
                items.stream().map(IncomeProjection::annualNet).reduce(BigDecimal.ZERO, BigDecimal::add),
                items.stream().map(IncomeProjection::monthlyGross).reduce(BigDecimal.ZERO, BigDecimal::add),
                items.stream().map(IncomeProjection::monthlyTax).reduce(BigDecimal.ZERO, BigDecimal::add),
                items.stream().map(IncomeProjection::monthlyNet).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private static WithdrawalResult sumWithdrawals(List<WithdrawalResult> items) {
        return new WithdrawalResult(
                items.stream().map(WithdrawalResult::gross).reduce(BigDecimal.ZERO, BigDecimal::add),
                items.stream().map(WithdrawalResult::tax).reduce(BigDecimal.ZERO, BigDecimal::add),
                items.stream().map(WithdrawalResult::net).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private static BigDecimal checkedWithdrawalRate(BigDecimal rate) {
        if (rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("Stopa wypłaty musi mieścić się w zakresie 0–100%.");
        }
        return rate;
    }

    /** Final nominal value of the base scenario, summed over accounts, with every contribution and return changed. */
    private BigDecimal finalNominal(List<Part> parts, Context ctx, BigDecimal contributionFactor, BigDecimal returnShift) {
        BigDecimal total = BigDecimal.ZERO;
        for (Part part : parts) {
            BigDecimal contribution = Rounding.money(part.contribution().multiply(contributionFactor));
            BigDecimal annualReturn = part.returns().get("BASE").add(returnShift);
            total = total.add(runPart(part, annualReturn, contribution, ctx).finalPoint().nominalValue());
        }
        return total;
    }

    private List<SensitivityItem> sensitivity(List<Part> parts, Context ctx) {
        BigDecimal base = finalNominal(parts, ctx, BigDecimal.ONE, BigDecimal.ZERO);
        List<SensitivityItem> items = new ArrayList<>();
        if (parts.stream().anyMatch(p -> p.contribution().signum() > 0)) {
            BigDecimal variant = finalNominal(parts, ctx, CONTRIBUTION_STEP, BigDecimal.ZERO);
            items.add(new SensitivityItem("Wpłaty miesięczne o 10% wyższe", base, variant, variant.subtract(base)));
        }
        BigDecimal up = finalNominal(parts, ctx, BigDecimal.ONE, ONE_PERCENT_POINT);
        items.add(new SensitivityItem("Stopa zwrotu o 1 pkt proc. wyższa", base, up, up.subtract(base)));
        boolean canLower = parts.stream().allMatch(
                p -> p.returns().get("BASE").subtract(ONE_PERCENT_POINT).compareTo(BigDecimal.ONE.negate()) > 0);
        if (canLower) {
            BigDecimal down = finalNominal(parts, ctx, BigDecimal.ONE, ONE_PERCENT_POINT.negate());
            items.add(new SensitivityItem("Stopa zwrotu o 1 pkt proc. niższa", base, down, down.subtract(base)));
        }
        return items;
    }

    private LocalDate startDate(String text) {
        if (text == null || text.isBlank()) {
            return LocalDate.now(clock);
        }
        try {
            return LocalDate.parse(text.strip());
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("Data początkowa musi mieć format RRRR-MM-DD.");
        }
    }

    private static BigDecimal sum(List<Part> parts, Function<Part, BigDecimal> field) {
        return parts.stream().map(field).reduce(BigDecimal.ZERO, BigDecimal::add);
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

    private static BigDecimal nonNegative(BigDecimal value, String label) {
        BigDecimal amount = value == null ? BigDecimal.ZERO : value;
        if (amount.signum() < 0) {
            throw new IllegalArgumentException(label + " nie może być ujemna.");
        }
        return amount;
    }

    private static BigDecimal taxRate(BigDecimal value, String label) {
        BigDecimal rate = value == null ? BigDecimal.ZERO : value;
        if (rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException(label + " musi mieścić się w zakresie 0–100%.");
        }
        return rate;
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}