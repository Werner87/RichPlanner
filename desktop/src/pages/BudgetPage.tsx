import { useEffect, useMemo, useRef, useState } from 'react';
import {
  fetchExpenseAverage,
  fetchSetting,
  runBudget,
  saveSetting,
  type BudgetFrequency,
  type BudgetRequest,
  type BudgetSummary,
  type ExpenseAverage,
  type ExpensePeriod,
} from '../api';
import { useChartTheme } from '../charts/chartTheme';
import { CATEGORIES } from '../budget/categories';
import { monthLabel } from '../budget/months';
import Chart from '../charts/Chart';
import ChartCard from '../components/ChartCard';
import ExpensesSection from '../components/ExpensesSection';
import Notice from '../components/Notice';
import Tile from '../components/Tile';
import { fmtMoney, fmtPercent, signClass } from '../format';
import Help from '../help/Help';

const SETTING_KEY = 'budget.data';

/** One line as typed. An empty name and amount means the line is still blank and is ignored. */
type LineForm = { id: string; name: string; category: string; amount: string; frequency: BudgetFrequency };
/** Whether the average of the everyday spending (stored purchases) is counted among the expenses, and over what period. */
type DailyForm = { include: boolean; period: ExpensePeriod; /** typed by hand, used only with the CUSTOM period */ months: string };
type BudgetForm = { incomes: LineForm[]; expenses: LineForm[]; daily: DailyForm };

/** `months` is how far back the choice reaches, used to say so when the history of purchases is shorter. */
const PERIODS: { value: ExpensePeriod; label: string; months?: number }[] = [
  { value: 'THIS_MONTH', label: 'Tylko ten miesiąc', months: 1 },
  { value: 'LAST_2', label: 'Ostatnie 2 miesiące', months: 2 },
  { value: 'LAST_3', label: 'Ostatnie 3 miesiące', months: 3 },
  { value: 'LAST_6', label: 'Ostatnie 6 miesięcy', months: 6 },
  { value: 'LAST_12', label: 'Ostatnie 12 miesięcy', months: 12 },
  { value: 'ALL', label: 'Od pierwszych zakupów' },
  { value: 'CUSTOM', label: 'Inna liczba miesięcy…' },
];

const MAX_CUSTOM_MONTHS = 120;

/** The typed number of months when it is a whole number from 1 to 120, otherwise null. */
const customMonths = (text: string): number | null => {
  const value = Number(text.trim());
  return Number.isInteger(value) && value >= 1 && value <= MAX_CUSTOM_MONTHS ? value : null;
};

const DEFAULT_DAILY: DailyForm = { include: true, period: 'LAST_3', months: '4' };
const EMPTY: BudgetForm = { incomes: [], expenses: [], daily: DEFAULT_DAILY };

const newLine = (category = ''): LineForm => ({ id: String(Date.now() + Math.random()), name: '', category, amount: '', frequency: 'MONTHLY' });

function parse(stored: string | null): BudgetForm {
  if (!stored) {
    return EMPTY;
  }
  try {
    const value = JSON.parse(stored) as Partial<BudgetForm>;
    const period = PERIODS.some((p) => p.value === value.daily?.period) ? (value.daily?.period as ExpensePeriod) : DEFAULT_DAILY.period;
    return {
      incomes: value.incomes ?? [],
      expenses: value.expenses ?? [],
      daily: {
        include: value.daily?.include ?? DEFAULT_DAILY.include,
        period,
        months: typeof value.daily?.months === 'string' ? value.daily.months : DEFAULT_DAILY.months,
      },
    };
  } catch {
    return EMPTY;
  }
}

function toRequest(form: BudgetForm, average: ExpenseAverage | null): BudgetRequest {
  const convert = (lines: LineForm[], label: string, withCategory: boolean) =>
    lines
      .filter((line) => line.name.trim() !== '' || line.amount.trim() !== '')
      .map((line, index) => {
        const amount = Number(line.amount.trim().replace(/\s/g, '').replace(',', '.'));
        if (line.name.trim() === '') {
          throw new Error(`${label} ${index + 1}: wpisz nazwę.`);
        }
        if (line.amount.trim() === '' || !Number.isFinite(amount)) {
          throw new Error(`${label} „${line.name.trim()}”: wpisz kwotę.`);
        }
        return {
          name: line.name.trim(),
          category: withCategory ? line.category || 'Inne' : null,
          amount: amount.toFixed(2),
          frequency: line.frequency,
        };
      });
  // The everyday spending joins the typed expenses as one monthly line per category, so the chart adds them up.
  const daily =
    form.daily.include && average
      ? average.categories.map((category) => ({ name: 'Wydatki codzienne', category: category.name, amount: category.total, frequency: 'MONTHLY' as const }))
      : [];
  return { incomes: convert(form.incomes, 'Przychód', false), expenses: [...convert(form.expenses, 'Wydatek', true), ...daily] };
}

const money = (value: number) => fmtMoney(String(value));

/** What the summary does with the stored purchases, in words, so a zero or a small number is never a mystery. */
function dailyNote(daily: DailyForm, average: ExpenseAverage | null): string {
  if (!daily.include) {
    return 'Zapisane zakupy nie wchodzą do podsumowania.';
  }
  if (daily.period === 'CUSTOM' && customMonths(daily.months) === null) {
    return `Wpisz liczbę miesięcy od 1 do ${MAX_CUSTOM_MONTHS}. Do tego czasu zapisane zakupy nie są doliczane.`;
  }
  if (!average) {
    return 'Wczytywanie średniej…';
  }
  if (average.months === 0 || !average.from || !average.to) {
    return 'Nie zapisano jeszcze żadnych zakupów, więc nic nie jest doliczane.';
  }
  const range = average.from === average.to ? monthLabel(average.to) : `${monthLabel(average.from)} – ${monthLabel(average.to)}`;
  const what =
    average.months === 1
      ? `zakupy z miesiąca ${range}`
      : `średnia z ${average.months} mies. (${range})`;
  const asked = daily.period === 'CUSTOM' ? customMonths(daily.months) : PERIODS.find((p) => p.value === daily.period)?.months;
  const shorter = asked !== undefined && asked !== null && average.months < asked;
  return (
    `Doliczane do wydatków: ${fmtMoney(average.monthlyTotal)} miesięcznie, ${what}. ` +
    'Miesiące bez zakupów liczą się jako zero, a bieżący miesiąc w całości, nawet jeśli jeszcze trwa.' +
    (shorter ? ` Okres jest krótszy niż wybrany, bo pierwsze zakupy zapisano dopiero w ${monthLabel(average.from)}.` : '')
  );
}

/** A budget typed by the user. It is kept as a setting and summarized by the backend; no real portfolio data is read. */
export default function BudgetPage() {
  const [form, setForm] = useState<BudgetForm>(EMPTY);
  const [loaded, setLoaded] = useState(false);
  const [summary, setSummary] = useState<BudgetSummary | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [average, setAverage] = useState<ExpenseAverage | null>(null);
  const [purchasesVersion, setPurchasesVersion] = useState(0);
  const saveTimer = useRef<number | undefined>(undefined);
  const calcTimer = useRef<number | undefined>(undefined);

  useEffect(() => {
    fetchSetting(SETTING_KEY)
      .then((stored) => {
        setForm(parse(stored));
        setLoaded(true);
      })
      .catch((e: Error) => setError(e.message));
  }, []);

  // The average is computed by the backend from the stored purchases; it is fetched again when they or the period change.
  useEffect(() => {
    if (!loaded) {
      return;
    }
    const months = customMonths(form.daily.months);
    if (form.daily.period === 'CUSTOM' && months === null) {
      // a half-typed number: nothing is counted until it is a valid one, and the note under the field says so
      setAverage(null);
      return;
    }
    fetchExpenseAverage(form.daily.period, months ?? undefined)
      .then((result) => {
        setAverage(result);
        setError(null);
      })
      .catch((e: Error) => setError(e.message));
  }, [loaded, form.daily.period, form.daily.months, purchasesVersion]);

  useEffect(() => {
    if (!loaded) {
      return;
    }
    window.clearTimeout(calcTimer.current);
    calcTimer.current = window.setTimeout(() => {
      try {
        const request = toRequest(form, average);
        runBudget(request)
          .then((result) => {
            setSummary(result);
            setError(null);
          })
          .catch((e: Error) => setError(e.message));
      } catch (e) {
        setError(e instanceof Error ? e.message : String(e));
      }
    }, 350);
    return () => window.clearTimeout(calcTimer.current);
  }, [form, loaded, average]);

  const change = (next: BudgetForm) => {
    setForm(next);
    window.clearTimeout(saveTimer.current);
    saveTimer.current = window.setTimeout(() => {
      saveSetting(SETTING_KEY, JSON.stringify(next)).catch(() => undefined);
    }, 500);
  };

  const update = (kind: 'incomes' | 'expenses', id: string, patch: Partial<LineForm>) =>
    change({ ...form, [kind]: form[kind].map((line) => (line.id === id ? { ...line, ...patch } : line)) });
  const remove = (kind: 'incomes' | 'expenses', id: string) => change({ ...form, [kind]: form[kind].filter((line) => line.id !== id) });
  const add = (kind: 'incomes' | 'expenses') => change({ ...form, [kind]: [...form[kind], newLine(kind === 'expenses' ? 'Mieszkanie' : '')] });

  if (!loaded) {
    return error ? <p className="fail">{error}</p> : <p className="muted">Wczytywanie…</p>;
  }

  const lines = (kind: 'incomes' | 'expenses') => (
    <>
      {form[kind].map((line) => (
        <div key={line.id} className="budget-row">
          <label className="sim-field">
            <span>Nazwa</span>
            <input value={line.name} onChange={(e) => update(kind, line.id, { name: e.target.value })} placeholder={kind === 'incomes' ? 'np. Pensja' : 'np. Czynsz'} />
          </label>
          {kind === 'expenses' && (
            <label className="sim-field">
              <span>Kategoria</span>
              <select value={line.category || 'Inne'} onChange={(e) => update(kind, line.id, { category: e.target.value })}>
                {CATEGORIES.map((category) => (
                  <option key={category} value={category}>
                    {category}
                  </option>
                ))}
              </select>
            </label>
          )}
          <label className="sim-field">
            <span>Kwota (PLN)</span>
            <input value={line.amount} onChange={(e) => update(kind, line.id, { amount: e.target.value })} inputMode="decimal" />
          </label>
          <label className="sim-field">
            <span>Jak często</span>
            <select value={line.frequency} onChange={(e) => update(kind, line.id, { frequency: e.target.value as BudgetFrequency })}>
              <option value="MONTHLY">Co miesiąc</option>
              <option value="YEARLY">Raz w roku</option>
            </select>
          </label>
          <button className="btn remove" onClick={() => remove(kind, line.id)}>
            Usuń
          </button>
        </div>
      ))}
      <div className="actions">
        <button className="btn" onClick={() => add(kind)}>
          {kind === 'incomes' ? 'Dodaj przychód' : 'Dodaj wydatek'}
        </button>
      </div>
    </>
  );

  return (
    <>
      <p className="muted small">
        Wpisz swoje przychody i wydatki, a zobaczysz nadwyżkę i stopę oszczędności. Kwoty roczne są przeliczane na miesiąc. Dane są zapisywane lokalnie na tym
        komputerze, a aplikacja nie łączy ich z portfelem. To narzędzie edukacyjne, a nie porada finansowa.
      </p>

      <section className="card">
        <h2>Przychody</h2>
        <p className="muted small">Kwoty po opodatkowaniu, czyli to, co faktycznie wpływa na konto.</p>
        {lines('incomes')}
      </section>

      <section className="card">
        <h2>Wydatki</h2>
        {lines('expenses')}
        <div className="daily-include">
          <label className="expense-duplicate">
            <input
              type="checkbox"
              checked={form.daily.include}
              onChange={(e) => change({ ...form, daily: { ...form.daily, include: e.target.checked } })}
            />
            <span>Wliczaj do wydatków średnią miesięczną z zapisanych zakupów (sekcja „Wydatki codzienne” niżej)</span>
          </label>
          {form.daily.include && (
            <div className="daily-period">
              <label className="sim-field">
                <span>Okres, z którego liczyć</span>
                <select value={form.daily.period} onChange={(e) => change({ ...form, daily: { ...form.daily, period: e.target.value as ExpensePeriod } })}>
                  {PERIODS.map((p) => (
                    <option key={p.value} value={p.value}>
                      {p.label}
                    </option>
                  ))}
                </select>
              </label>
              {form.daily.period === 'CUSTOM' && (
                <label className="sim-field">
                  <span>Liczba miesięcy (1–{MAX_CUSTOM_MONTHS})</span>
                  <input
                    type="number"
                    min={1}
                    max={MAX_CUSTOM_MONTHS}
                    step={1}
                    value={form.daily.months}
                    onChange={(e) => change({ ...form, daily: { ...form.daily, months: e.target.value } })}
                  />
                </label>
              )}
            </div>
          )}
          <p className="muted small">{dailyNote(form.daily, average)}</p>
        </div>
      </section>

      <ExpensesSection onChanged={() => setPurchasesVersion((n) => n + 1)} />

      {error && <Notice kind="fail" where="Budżet">{error}</Notice>}
      {summary && <Results summary={summary} />}
    </>
  );
}

function Results({ summary }: { summary: BudgetSummary }) {
  const { series, ink } = useChartTheme();
  const rate = summary.savingsRate;
  const hasData = Number(summary.monthlyIncome) > 0 || Number(summary.monthlyExpenses) > 0;

  const categories = summary.categories;
  const barOption = useMemo(
    () => ({
      animation: false,
      textStyle: { fontFamily: 'Segoe UI, system-ui, sans-serif' },
      grid: { left: 8, right: 24, top: 8, bottom: 8, containLabel: true },
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' }, valueFormatter: (v: number) => money(v) },
      xAxis: { type: 'value', axisLabel: { color: ink.secondary }, splitLine: { lineStyle: { color: ink.grid } } },
      yAxis: {
        type: 'category',
        inverse: true,
        data: categories.map((c) => c.name),
        axisLabel: { color: ink.secondary },
        axisLine: { lineStyle: { color: ink.axis } },
      },
      series: [
        {
          type: 'bar',
          barMaxWidth: 22,
          itemStyle: { color: series[0], borderRadius: [0, 4, 4, 0] },
          data: categories.map((c) => Number(c.monthly)),
        },
      ],
    }),
    [categories, series, ink],
  );

  const pie = (
    <Chart
      height={300}
      label="Struktura wydatków"
      option={{
        animation: false,
        tooltip: { trigger: 'item', valueFormatter: (v: number) => money(v) },
        legend: { bottom: 0, textStyle: { color: ink.secondary } },
        series: [
          {
            type: 'pie',
            radius: ['38%', '68%'],
            label: { color: ink.primary, formatter: '{b}: {d}%' },
            itemStyle: { borderColor: ink.surface, borderWidth: 2 },
            data: categories.map((c, index) => ({ name: c.name, value: Number(c.monthly), itemStyle: { color: series[index % series.length] } })),
          },
        ],
      }}
    />
  );

  return (
    <>
      <div className="tiles">
        <Tile label="Przychody miesięcznie" value={fmtMoney(summary.monthlyIncome)} sub={`rocznie ${fmtMoney(summary.annualIncome)}`} />
        <Tile label="Wydatki miesięcznie" value={fmtMoney(summary.monthlyExpenses)} sub={`rocznie ${fmtMoney(summary.annualExpenses)}`} />
        <Tile
          label="Nadwyżka miesięcznie"
          help="budgetSurplus"
          value={fmtMoney(summary.monthlySurplus)}
          tone={signClass(summary.monthlySurplus)}
          sub={`rocznie ${fmtMoney(summary.annualSurplus)}`}
        />
        <Tile
          label="Stopa oszczędności"
          help="savingsRate"
          value={rate == null ? '—' : fmtPercent(rate)}
          tone={rate == null ? '' : signClass(rate)}
          sub={rate == null ? 'dodaj przychód' : Number(rate) < 0 ? 'wydajesz więcej, niż zarabiasz' : 'część dochodu, która zostaje'}
        />
      </div>

      {hasData && categories.length > 0 && (
        <ChartCard
          title="Na co idą pieniądze"
          subtitle="Miesięczne wydatki według kategorii."
          table={{
            headers: ['Kategoria', 'Miesięcznie', 'Udział'],
            rows: categories.map((c) => [c.name, fmtMoney(c.monthly), fmtPercent(c.share)]),
          }}
          pie={pie}
        >
          <Chart option={barOption} height={Math.max(180, categories.length * 40 + 40)} label="Wydatki według kategorii" />
        </ChartCard>
      )}
      {!hasData && <p className="muted">Dodaj przychody i wydatki, żeby zobaczyć podsumowanie.</p>}
      <p className="muted small">
        <Help term="savingsRate">Stopa oszczędności</Help> to nadwyżka podzielona przez przychody. Im wyższa, tym szybciej rośnie kapitał potrzebny do niezależności i
        tym mniej potrzeba, żeby z niego żyć.
      </p>
    </>
  );
}
