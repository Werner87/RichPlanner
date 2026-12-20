import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { fetchPortfolio, fetchSetting, runFi, saveSetting, type FiRequest, type FiResponse, type Portfolio, type StartMode } from '../api';
import { useChartTheme } from '../charts/chartTheme';
import Chart from '../charts/Chart';
import ChartCard from '../components/ChartCard';
import Notice from '../components/Notice';
import PercentChoice from '../components/PercentChoice';
import Tile from '../components/Tile';
import { fmtDate, fmtMoney, fmtPercent } from '../format';
import Help from '../help/Help';
import type { TermKey } from '../help/glossary';

type Props = { onNavigate: (page: string) => void };

const SETTING_KEY = 'fi.form';

/** What the user typed. Percentages are typed as percent ("4", "7,5"), money as plain numbers. */
type FormState = {
  mode: StartMode;
  capital: string;
  expenses: string;
  withdrawal: string;
  tax: string;
  gainShare: string;
  monthly: string;
  indexation: string;
  ret: string;
  inflation: string;
  fee: string;
  horizon: string;
  age: string;
  targetYears: string;
};

const DEFAULT_FORM: FormState = {
  mode: 'PORTFOLIO',
  capital: '',
  expenses: '',
  withdrawal: '4',
  tax: '0',
  gainShare: '50',
  monthly: '0',
  indexation: '0',
  ret: '7',
  inflation: '3',
  fee: '0',
  horizon: '40',
  age: '',
  targetYears: '',
};

const VARIANT_LABELS = { LEAN: 'Oszczędny', STANDARD: 'Standardowy', FAT: 'Komfortowy' } as const;

function parseForm(stored: string | null): FormState {
  if (!stored) {
    return DEFAULT_FORM;
  }
  try {
    return { ...DEFAULT_FORM, ...(JSON.parse(stored) as Partial<FormState>) };
  } catch {
    return DEFAULT_FORM;
  }
}

function number(text: string, label: string): number | null {
  const trimmed = text.trim().replace(',', '.');
  if (trimmed === '') {
    return null;
  }
  const value = Number(trimmed);
  if (!Number.isFinite(value)) {
    throw new Error(`${label}: wpisz liczbę, np. 4,5.`);
  }
  return value;
}

const fraction = (text: string, label: string): string | null => {
  const value = number(text, label);
  return value == null ? null : (value / 100).toFixed(6);
};

const plain = (text: string, label: string): string | null => {
  const value = number(text, label);
  return value == null ? null : String(value);
};

function whole(text: string, label: string): number | null {
  const value = number(text, label);
  if (value == null) {
    return null;
  }
  if (!Number.isInteger(value)) {
    throw new Error(`${label}: podaj liczbę całkowitą.`);
  }
  return value;
}

function toRequest(form: FormState): FiRequest {
  return {
    startMode: form.mode,
    capital: form.mode === 'MANUAL' ? plain(form.capital, 'Kapitał początkowy') : null,
    monthlyExpenses: plain(form.expenses, 'Miesięczne wydatki'),
    withdrawalRate: fraction(form.withdrawal, 'Stopa wypłaty'),
    taxRate: fraction(form.tax, 'Stawka podatku'),
    gainShare: fraction(form.gainShare, 'Udział zysku'),
    monthlyContribution: plain(form.monthly, 'Wpłata miesięczna'),
    contributionGrowth: fraction(form.indexation, 'Wzrost wpłat'),
    annualReturn: fraction(form.ret, 'Stopa zwrotu'),
    annualInflation: fraction(form.inflation, 'Inflacja'),
    annualFee: fraction(form.fee, 'Koszty'),
    horizonYears: whole(form.horizon, 'Horyzont'),
    currentAge: whole(form.age, 'Wiek'),
    targetYears: whole(form.targetYears, 'Cel w latach'),
    leanShare: null,
    fatShare: null,
  };
}

function Field({ label, hint, help, children }: { label: string; hint?: string; help?: TermKey; children: ReactNode }) {
  return (
    <label className="sim-field">
      <span>
        {label}
        {help && <Help term={help} />}
      </span>
      {children}
      {hint && <span className="hint">{hint}</span>}
    </label>
  );
}

const money = (value: number) => fmtMoney(String(value));

function duration(months: number | null): string {
  if (months == null) {
    return 'poza horyzontem';
  }
  if (months === 0) {
    return 'już teraz';
  }
  const years = Math.floor(months / 12);
  const rest = months % 12;
  return [years > 0 ? `${years} l.` : '', rest > 0 ? `${rest} mies.` : ''].filter(Boolean).join(' ');
}

/** A forecast from the user's assumptions, never real data. The real portfolio only supplies the starting capital. */
export default function FiPage({ onNavigate }: Props) {
  const [portfolio, setPortfolio] = useState<Portfolio | null>(null);
  const [form, setForm] = useState<FormState>(DEFAULT_FORM);
  const [loaded, setLoaded] = useState(false);
  const [result, setResult] = useState<FiResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const saveTimer = useRef<number | undefined>(undefined);

  useEffect(() => {
    Promise.all([fetchPortfolio(), fetchSetting(SETTING_KEY)])
      .then(([p, stored]) => {
        const saved = parseForm(stored);
        setPortfolio(p);
        setForm({ ...saved, mode: p.accounts.length > 0 ? saved.mode : 'MANUAL' });
        setLoaded(true);
      })
      .catch((e: Error) => setError(e.message));
  }, []);

  const update = <K extends keyof FormState>(key: K, value: FormState[K]) => {
    setForm((current) => {
      const next = { ...current, [key]: value };
      window.clearTimeout(saveTimer.current);
      saveTimer.current = window.setTimeout(() => {
        saveSetting(SETTING_KEY, JSON.stringify(next)).catch(() => undefined);
      }, 500);
      return next;
    });
  };

  const calculate = async () => {
    setError(null);
    setBusy(true);
    try {
      setResult(await runFi(toRequest(form)));
    } catch (e) {
      setResult(null);
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  if (!loaded) {
    return error ? <p className="fail">{error}</p> : <p className="muted">Wczytywanie…</p>;
  }
  const hasPortfolio = (portfolio?.accounts.length ?? 0) > 0;

  return (
    <>
      <p className="muted small">
        Kalkulator pokazuje, ile kapitału potrzebujesz, żeby żyć z jego wypłat, i kiedy możesz go uzbierać przy założeniach, które tu wpisujesz.
        Wszystkie kwoty są w dzisiejszych cenach. To nie są dane rzeczywiste ani porada finansowa czy podatkowa.
      </p>

      <section className="card">
        <h2>Ile potrzebujesz</h2>
        <div className="sim-grid">
          <Field label="Miesięczne wydatki po podatku (PLN)" hint="Ile chcesz mieć do wydania co miesiąc, w dzisiejszych cenach.">
            <input value={form.expenses} onChange={(e) => update('expenses', e.target.value)} inputMode="decimal" placeholder="np. 5000" />
          </Field>
          <Field label="Stopa bezpiecznej wypłaty" help="safeWithdrawal" hint="Ile procent kapitału wypłacasz rocznie.">
            <PercentChoice
              label="Stopa wypłaty"
              value={form.withdrawal}
              onChange={(value) => update('withdrawal', value)}
              presets={[
                { value: '3', label: '3% (ostrożnie)' },
                { value: '3.5', label: '3,5%' },
                { value: '4', label: '4% (reguła kciuka)' },
                { value: '5', label: '5% (śmiało)' },
              ]}
            />
          </Field>
          <Field label="Podatek od zysku przy wypłacie" help="taxAssumption" hint="Założenie do edycji, nie porada podatkowa.">
            <PercentChoice
              label="Podatek"
              value={form.tax}
              onChange={(value) => update('tax', value)}
              presets={[
                { value: '0', label: 'Brak (np. IKE po spełnieniu warunków)' },
                { value: '19', label: '19% od zysku (zwykłe konto)' },
              ]}
            />
          </Field>
          {Number(form.tax.replace(',', '.')) > 0 && (
            <Field label="Udział zysku w wypłacie" help="gainShare" hint="Jaka część wypłaty jest zyskiem, a nie wpłaconym kapitałem.">
              <PercentChoice
                label="Udział zysku"
                value={form.gainShare}
                onChange={(value) => update('gainShare', value)}
                presets={[
                  { value: '30', label: '30%' },
                  { value: '50', label: '50%' },
                  { value: '70', label: '70%' },
                  { value: '100', label: '100% (najostrożniej)' },
                ]}
              />
            </Field>
          )}
        </div>
      </section>

      <section className="card">
        <h2>Skąd startujesz</h2>
        <div className="seg" role="group" aria-label="Skąd kapitał początkowy">
          <button className={form.mode === 'PORTFOLIO' ? 'seg-item active' : 'seg-item'} disabled={!hasPortfolio} onClick={() => update('mode', 'PORTFOLIO')}>
            Z mojego portfela
          </button>
          <button className={form.mode === 'MANUAL' ? 'seg-item active' : 'seg-item'} onClick={() => update('mode', 'MANUAL')}>
            Wpiszę sam
          </button>
        </div>
        {!hasPortfolio && (
          <p className="muted small">
            Brak zaimportowanego portfela.{' '}
            <button className="link" onClick={() => onNavigate('import')}>
              Zaimportuj raport
            </button>
            , żeby zacząć od prawdziwych środków.
          </p>
        )}
        {form.mode === 'PORTFOLIO' && hasPortfolio && (
          <p className="muted small">Kapitał początkowy to wartość majątku wszystkich kont z ostatnich raportów. Portfel nie jest zmieniany.</p>
        )}
        <div className="sim-grid">
          {form.mode === 'MANUAL' && (
            <Field label="Kapitał początkowy (PLN)">
              <input value={form.capital} onChange={(e) => update('capital', e.target.value)} inputMode="decimal" />
            </Field>
          )}
          <Field label="Wpłata miesięczna (PLN)" hint="Łącznie ze wszystkich kont.">
            <input value={form.monthly} onChange={(e) => update('monthly', e.target.value)} inputMode="decimal" />
          </Field>
          <Field label="Roczny wzrost wpłat (%)" help="indexation" hint="0 = stała kwota.">
            <input value={form.indexation} onChange={(e) => update('indexation', e.target.value)} inputMode="decimal" />
          </Field>
        </div>
      </section>

      <section className="card">
        <h2>Założenia</h2>
        <div className="sim-grid">
          <Field label="Stopa zwrotu rocznie (%)" help="annualReturn" hint="Nominalna, przed kosztami.">
            <input value={form.ret} onChange={(e) => update('ret', e.target.value)} inputMode="decimal" />
          </Field>
          <Field label="Inflacja rocznie (%)" help="inflation" hint="Służy do przeliczenia na dzisiejsze ceny.">
            <input value={form.inflation} onChange={(e) => update('inflation', e.target.value)} inputMode="decimal" />
          </Field>
          <Field label="Koszty rocznie (%)" help="fee" hint="Np. opłaty ETF i prowizje.">
            <input value={form.fee} onChange={(e) => update('fee', e.target.value)} inputMode="decimal" />
          </Field>
          <Field label="Horyzont (lata)" hint="Jak daleko szukamy daty niezależności.">
            <input value={form.horizon} onChange={(e) => update('horizon', e.target.value)} inputMode="numeric" />
          </Field>
          <Field label="Twój wiek (opcjonalnie)" hint="Pokaże wiek, w którym osiągniesz cel.">
            <input value={form.age} onChange={(e) => update('age', e.target.value)} inputMode="numeric" />
          </Field>
          <Field label="Chcę zdążyć w (lata, opcjonalnie)" help="coastFi" hint="Policzymy wymaganą wpłatę i kwotę Coast.">
            <input value={form.targetYears} onChange={(e) => update('targetYears', e.target.value)} inputMode="numeric" />
          </Field>
        </div>
        <div className="actions">
          <button className="btn primary" disabled={busy} onClick={calculate}>
            {busy ? 'Liczę…' : 'Oblicz'}
          </button>
        </div>
      </section>

      {error && <Notice kind="fail" where="Niezależność">{error}</Notice>}
      {result && <Results result={result} />}
    </>
  );
}

function Results({ result }: { result: FiResponse }) {
  const { series, ink } = useChartTheme();
  const standard = result.variants.find((v) => v.name === 'STANDARD') ?? result.variants[0];
  const hasAge = standard.ageAtFi != null;

  const option = useMemo(
    () => ({
      animation: false,
      textStyle: { fontFamily: 'Segoe UI, system-ui, sans-serif' },
      grid: { left: 8, right: 24, top: 16, bottom: 40, containLabel: true },
      legend: { bottom: 0, textStyle: { color: ink.secondary }, icon: 'roundRect', itemWidth: 12, itemHeight: 12 },
      tooltip: { trigger: 'axis', valueFormatter: (v: number) => money(v) },
      xAxis: { type: 'time', axisLine: { lineStyle: { color: ink.axis } }, axisLabel: { color: ink.secondary }, splitLine: { show: false } },
      yAxis: { type: 'value', scale: false, axisLabel: { color: ink.secondary }, splitLine: { lineStyle: { color: ink.grid } } },
      series: [
        {
          name: 'Kapitał (w dzisiejszych cenach)',
          type: 'line',
          symbol: 'none',
          lineStyle: { width: 2, type: 'dashed', color: series[0] },
          itemStyle: { color: series[0] },
          data: result.path.map((p) => [Date.parse(p.date), Number(p.realValue)]),
        },
        ...result.variants.map((variant, index) => ({
          name: `Cel: ${VARIANT_LABELS[variant.name].toLowerCase()}`,
          type: 'line',
          symbol: 'none',
          lineStyle: { width: 1.5, type: 'solid', color: series[index === 1 ? 2 : index === 0 ? 3 : 1] },
          itemStyle: { color: series[index === 1 ? 2 : index === 0 ? 3 : 1] },
          data: [
            [Date.parse(result.path[0].date), Number(variant.fiNumber)],
            [Date.parse(result.path[result.path.length - 1].date), Number(variant.fiNumber)],
          ],
        })),
      ],
    }),
    [result, series, ink],
  );

  const yearly = result.path.filter((p) => p.month % 12 === 0);
  const rows = yearly.map((p) => [fmtDate(p.date), fmtMoney(p.realValue), fmtMoney(p.nominalValue)]);

  return (
    <>
      <div className="forecast-banner">
        <Help term="forecast">PROGNOZA</Help>: wynik z założeń, nie dane rzeczywiste. Start: {fmtDate(result.start.startDate)}, kapitał{' '}
        {fmtMoney(result.start.capital)}.
      </div>
      {result.notes.map((note) => (
        <p key={note} className="muted small">
          {note}
        </p>
      ))}

      <div className="tiles">
        <Tile label="Kwota niezależności" help="fiNumber" value={fmtMoney(standard.fiNumber)} sub="poziom standardowy, dzisiejsze ceny" />
        <Tile
          label="Postęp"
          value={fmtPercent(standard.progress)}
          sub={standard.reached ? 'cel osiągnięty' : `brakuje ${fmtMoney(standard.missing)}`}
          tone={standard.reached ? 'ok' : ''}
        />
        <Tile
          label="Czas do celu"
          value={duration(standard.months)}
          sub={standard.date ? `około ${fmtDate(standard.date)}${hasAge ? `, w wieku ${standard.ageAtFi}` : ''}` : 'wydłuż horyzont lub zwiększ wpłaty'}
        />
        <Tile
          label="Roczna wypłata"
          value={fmtMoney(standard.annualGross)}
          sub={`po podatku ${fmtMoney(standard.annualNet)}, podatek ${fmtMoney(standard.annualTax)}`}
        />
      </div>

      <ChartCard
        title="Droga do niezależności"
        help="forecast"
        subtitle="Linia przerywana to prognozowany kapitał w dzisiejszych cenach. Poziome linie to kwoty niezależności trzech wariantów."
        table={{ headers: ['Stan na', 'Realnie (dzisiejsze ceny)', 'Nominalnie'], rows }}
      >
        <Chart option={option} height={320} anchor="start" label="Droga do niezależności finansowej" />
      </ChartCard>

      <section className="card">
        <h2>
          Warianty wydatków
          <Help term="fiVariants" />
        </h2>
        <table>
          <thead>
            <tr>
              <th>Wariant</th>
              <th className="num">Wydatki / mies.</th>
              <th className="num">Kwota niezależności</th>
              <th className="num">Postęp</th>
              <th className="num">Czas do celu</th>
              {hasAge && <th className="num">Wiek</th>}
              {result.target && (
                <th className="num">
                  Coast FI<Help term="coastFi" />
                </th>
              )}
            </tr>
          </thead>
          <tbody>
            {result.variants.map((variant) => (
              <tr key={variant.name}>
                <td>{VARIANT_LABELS[variant.name]}</td>
                <td className="num">{fmtMoney(variant.monthlyExpenses)}</td>
                <td className="num">{fmtMoney(variant.fiNumber)}</td>
                <td className="num">{fmtPercent(variant.progress)}</td>
                <td className="num">{duration(variant.months)}</td>
                {hasAge && <td className="num">{variant.ageAtFi ?? '—'}</td>}
                {result.target && (
                  <td className={`num ${variant.coastReached ? 'ok' : ''}`}>
                    {fmtMoney(variant.coastNumber)}
                    {variant.coastReached ? ' ✓' : ''}
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </table>
        {result.target && (
          <p className="muted small">
            Coast FI to kapitał, który po {result.target.years} latach urośnie sam do kwoty niezależności. Znaczek ✓ oznacza, że już go masz.
          </p>
        )}
      </section>

      {result.target && (
        <section className="card">
          <h2>Cel: za {result.target.years} lat</h2>
          {result.target.achievable ? (
            <p>
              Żeby osiągnąć poziom standardowy za {result.target.years} lat, potrzebujesz wpłacać <strong>{fmtMoney(result.target.requiredMonthly)}</strong>{' '}
              miesięcznie. Teraz wpłacasz {fmtMoney(result.target.currentMonthly)}
              {Number(result.target.extraMonthly) > 0 ? `, czyli brakuje ${fmtMoney(result.target.extraMonthly)} miesięcznie.` : ', więc cel jest osiągalny bez zmian.'}
            </p>
          ) : (
            <p className="fail">Przy tych założeniach nie da się osiągnąć celu w tym czasie żadną wpłatą.</p>
          )}
        </section>
      )}

      <section className="card">
        <h2>Co skraca drogę</h2>
        <p className="muted small">Zmiana jednego założenia, poziom standardowy. Wartość ujemna oznacza, że cel przyjdzie wcześniej.</p>
        <table>
          <thead>
            <tr>
              <th>Zmiana</th>
              <th className="num">Czas do celu</th>
              <th className="num">Różnica</th>
            </tr>
          </thead>
          <tbody>
            {result.levers.map((lever) => (
              <tr key={lever.label}>
                <td>{lever.label}</td>
                <td className="num">{duration(lever.months)}</td>
                <td className={`num ${lever.deltaMonths == null ? '' : lever.deltaMonths < 0 ? 'ok' : lever.deltaMonths > 0 ? 'fail' : ''}`}>
                  {lever.deltaMonths == null ? '—' : `${lever.deltaMonths > 0 ? '+' : ''}${lever.deltaMonths} mies.`}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </section>
    </>
  );
}
