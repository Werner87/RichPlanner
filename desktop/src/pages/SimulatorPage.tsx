import Notice from '../components/Notice';
import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import {
  createScenario,
  fetchPortfolio,
  fetchSetting,
  runSimulation,
  saveSetting,
  type Portfolio,
  type SimScenario,
  type SimulationResponse,
  type ValueBasis,
} from '../api';
import { useChartTheme } from '../charts/chartTheme';
import Chart from '../charts/Chart';
import ChartCard from '../components/ChartCard';
import Tile from '../components/Tile';
import Help from '../help/Help';
import type { TermKey } from '../help/glossary';
import type { LifeEventKind } from '../api';
import { fmtDate, fmtMoney, fmtPercent, signClass } from '../format';
import {
  BASIS_FIELD,
  BASIS_LABELS,
  DEFAULT_FORM,
  parseForm,
  REGULAR_TAX_PERCENT,
  SCENARIO_LABELS,
  SETTING_KEY,
  toRequest,
  withAccounts,
  type AccountForm,
  type EventForm,
  type FormState,
  type TaxMode,
} from '../simulator/form';

type Props = { onNavigate: (page: string) => void };

const money = (value: number) => fmtMoney(String(value));

/** A new event, by default a one-off deposit next month. */
function newEvent(): EventForm {
  const next = new Date();
  next.setMonth(next.getMonth() + 1);
  const month = `${next.getFullYear()}-${String(next.getMonth() + 1).padStart(2, '0')}`;
  return { id: String(Date.now() + Math.random()), month, kind: 'DEPOSIT', amount: '', accountId: '' };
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

/** A forecast, never real data. The real portfolio is only read to fill in the starting point. */
export default function SimulatorPage({ onNavigate }: Props) {
  const [portfolio, setPortfolio] = useState<Portfolio | null>(null);
  const [form, setForm] = useState<FormState>(DEFAULT_FORM);
  const [loaded, setLoaded] = useState(false);
  const [result, setResult] = useState<SimulationResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [basis, setBasis] = useState<ValueBasis>('NET_REAL');
  const [scenarioName, setScenarioName] = useState('');
  const [savedNote, setSavedNote] = useState<string | null>(null);
  const saveTimer = useRef<number | undefined>(undefined);

  useEffect(() => {
    Promise.all([fetchPortfolio(), fetchSetting(SETTING_KEY)])
      .then(([p, stored]) => {
        const saved = parseForm(stored);
        const hasPortfolio = p.accounts.length > 0;
        setPortfolio(p);
        setForm(withAccounts({ ...saved, mode: hasPortfolio ? saved.mode : 'MANUAL' }, p.accounts));
        setBasis(saved.goalBasis);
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

  const updateAccount = (id: number, patch: Partial<AccountForm>) =>
    update('accounts', { ...form.accounts, [String(id)]: { ...form.accounts[String(id)], ...patch } });

  const saveAsScenario = async () => {
    setError(null);
    setSavedNote(null);
    setBusy(true);
    try {
      const names = Object.fromEntries((portfolio?.accounts ?? []).map((a) => [String(a.id), a.name]));
      const saved = await createScenario({ name: scenarioName, description: '', request: toRequest(form, names), form });
      setSavedNote(`Zapisano scenariusz „${saved.name}”. Znajdziesz go w sekcji Scenariusze.`);
      setScenarioName('');
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  const calculate = async () => {
    setError(null);
    setBusy(true);
    try {
      const names = Object.fromEntries((portfolio?.accounts ?? []).map((a) => [String(a.id), a.name]));
      setResult(await runSimulation(toRequest(form, names)));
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
  const accounts = portfolio?.accounts ?? [];
  const manual = form.mode === 'MANUAL';

  return (
    <>
      <p className="muted small">
        Symulator liczy prognozę z założeń, które tu wpisujesz. To nie są dane rzeczywiste i niczego nie zmienia w
        Twoim portfelu. Wyniki zależą od założeń i nie są poradą inwestycyjną ani podatkową.
      </p>

      <section className="card">
        <h2>Punkt startowy</h2>
        <div className="seg" role="group" aria-label="Skąd kapitał początkowy">
          <button
            className={form.mode === 'PORTFOLIO' ? 'seg-item active' : 'seg-item'}
            disabled={accounts.length === 0}
            onClick={() => update('mode', 'PORTFOLIO')}
          >
            Z mojego portfela
          </button>
          <button className={form.mode === 'MANUAL' ? 'seg-item active' : 'seg-item'} onClick={() => update('mode', 'MANUAL')}>
            Wpiszę sam
          </button>
        </div>
        {accounts.length === 0 && (
          <p className="muted small">
            Brak zaimportowanego portfela.{' '}
            <button className="link" onClick={() => onNavigate('import')}>
              Zaimportuj raport
            </button>
            , żeby zacząć od prawdziwych środków.
          </p>
        )}
        {form.mode === 'PORTFOLIO' && accounts.length > 0 && (
          <>
            <p className="muted small">
              <Help term="accountSplit">Zaznacz konta i ustaw dla każdego własne założenia.</Help> Każde konto liczę osobno, a wynik łączny jest sumą kont.
              Pusta stopa zwrotu konta oznacza stopę ogólną z sekcji „Założenia”.
            </p>
            <div className="account-list">
              {accounts.map((account) => {
                const own = form.accounts[String(account.id)];
                if (!own) {
                  return null;
                }
                return (
                  <div key={account.id} className={own.selected ? 'account-box' : 'account-box off'}>
                    <label className="inline check account-title">
                      <input
                        type="checkbox"
                        checked={own.selected}
                        onChange={(e) => updateAccount(account.id, { selected: e.target.checked })}
                      />
                      {account.name} ({account.type === 'IKE' ? 'IKE' : 'zwykłe'}), wycena {fmtMoney(account.netWorth)}
                    </label>
                    {own.selected && (
                      <div className="sim-grid">
                        <Field label="Wpłata miesięczna (PLN)">
                          <input
                            value={own.monthly}
                            onChange={(e) => updateAccount(account.id, { monthly: e.target.value })}
                            inputMode="decimal"
                          />
                        </Field>
                        <Field label="Podatek" help="taxAssumption" hint="Stawka od zysku przy wypłacie. Założenie do edycji, nie porada podatkowa.">
                          <select
                            value={own.taxMode}
                            onChange={(e) => updateAccount(account.id, { taxMode: e.target.value as TaxMode })}
                          >
                            <option value="none">Brak (np. IKE po spełnieniu warunków)</option>
                            <option value="regular">{REGULAR_TAX_PERCENT}% od zysku (zwykłe konto)</option>
                            <option value="custom">Własna stawka</option>
                          </select>
                        </Field>
                        {own.taxMode === 'custom' && (
                          <Field label="Stawka podatku (%)">
                            <input
                              value={own.taxCustom}
                              onChange={(e) => updateAccount(account.id, { taxCustom: e.target.value })}
                              inputMode="decimal"
                            />
                          </Field>
                        )}
                        <Field label="Stopa zwrotu konta (%)" help="annualReturn" hint="Puste = stopa ogólna.">
                          <input
                            value={own.ret}
                            onChange={(e) => updateAccount(account.id, { ret: e.target.value })}
                            inputMode="decimal"
                          />
                        </Field>
                      </div>
                    )}
                  </div>
                );
              })}
            </div>
          </>
        )}
        {form.mode === 'MANUAL' && (
          <div className="sim-grid">
            <Field label="Kapitał początkowy (PLN)">
              <input value={form.capital} onChange={(e) => update('capital', e.target.value)} inputMode="decimal" />
            </Field>
            <Field label="Podstawa kosztowa (PLN)" help="costBasis" hint="Ile zapłaciłeś za ten kapitał. Puste = tyle co kapitał.">
              <input value={form.costBasis} onChange={(e) => update('costBasis', e.target.value)} inputMode="decimal" />
            </Field>
            <Field label="Data wyceny" hint="RRRR-MM-DD. Puste = dziś.">
              <input value={form.startDate} onChange={(e) => update('startDate', e.target.value)} placeholder="2026-12-20" />
            </Field>
          </div>
        )}
      </section>

      <section className="card">
        <h2>Założenia</h2>
        <div className="sim-grid">
          {manual && (
            <Field label="Wpłata miesięczna (PLN)">
              <input value={form.monthly} onChange={(e) => update('monthly', e.target.value)} inputMode="decimal" />
            </Field>
          )}
          <Field label="Roczny wzrost wpłat (%)" help="indexation" hint="Indeksacja raz w roku, dla wszystkich kont. 0 = stała kwota.">
            <input value={form.indexation} onChange={(e) => update('indexation', e.target.value)} inputMode="decimal" />
          </Field>
          <Field label="Horyzont (lata)">
            <input value={form.years} onChange={(e) => update('years', e.target.value)} inputMode="decimal" />
          </Field>
          <Field label="Stopa zwrotu rocznie (%)" help="annualReturn" hint="Nominalna, przed kosztami. Bazowy scenariusz.">
            <input value={form.ret} onChange={(e) => update('ret', e.target.value)} inputMode="decimal" />
          </Field>
          <Field label="Inflacja rocznie (%)" help="inflation" hint="Służy tylko do wartości realnej, nie obniża stopy drugi raz.">
            <input value={form.inflation} onChange={(e) => update('inflation', e.target.value)} inputMode="decimal" />
          </Field>
          <Field label="Koszty rocznie (%)" help="fee" hint="Np. opłaty ETF i prowizje, liczone od salda.">
            <input value={form.fee} onChange={(e) => update('fee', e.target.value)} inputMode="decimal" />
          </Field>
        </div>
        <div className="sim-row">
          <label className="inline check">
            <input type="checkbox" checked={form.threeScenarios} onChange={(e) => update('threeScenarios', e.target.checked)} />
            Pokaż trzy scenariusze (ostrożny, bazowy, optymistyczny)<Help term="scenarios" />
          </label>
          {form.threeScenarios && (
            <>
              <label className="inline">
                Ostrożny (%)
                <input value={form.retLow} onChange={(e) => update('retLow', e.target.value)} inputMode="decimal" />
              </label>
              <label className="inline">
                Optymistyczny (%)
                <input value={form.retHigh} onChange={(e) => update('retHigh', e.target.value)} inputMode="decimal" />
              </label>
            </>
          )}
        </div>
      </section>

      <section className="card">
        <h2>
          Wydarzenia życiowe
          <Help term="lifeEvents" />
        </h2>
        <p className="muted small">
          Dodaj to, co zmieni plan w konkretnym miesiącu: jednorazową wpłatę lub wypłatę albo nową wysokość miesięcznej wpłaty. Wypłata płaci podatek od swojej
          części zysku i nie może przekroczyć wartości portfela.
        </p>
        {form.events.map((event) => {
          const patch = (change: Partial<EventForm>) =>
            update('events', form.events.map((e) => (e.id === event.id ? { ...e, ...change } : e)));
          const picked = accounts.filter((a) => form.accounts[String(a.id)]?.selected);
          return (
            <div key={event.id} className="event-row">
              <Field label="Miesiąc">
                <input type="month" value={event.month} onChange={(e) => patch({ month: e.target.value })} />
              </Field>
              <Field label="Co się dzieje">
                <select value={event.kind} onChange={(e) => patch({ kind: e.target.value as LifeEventKind })}>
                  <option value="DEPOSIT">Jednorazowa wpłata</option>
                  <option value="WITHDRAWAL">Jednorazowa wypłata</option>
                  <option value="CONTRIBUTION_CHANGE">Nowa wpłata miesięczna</option>
                </select>
              </Field>
              <Field label={event.kind === 'CONTRIBUTION_CHANGE' ? 'Nowa kwota miesięcznie (PLN)' : 'Kwota (PLN)'}>
                <input value={event.amount} onChange={(e) => patch({ amount: e.target.value })} inputMode="decimal" />
              </Field>
              {form.mode === 'PORTFOLIO' && picked.length > 1 && (
                <Field label="Konto">
                  <select value={event.accountId} onChange={(e) => patch({ accountId: e.target.value })}>
                    <option value="">Wybierz konto…</option>
                    {picked.map((a) => (
                      <option key={a.id} value={String(a.id)}>
                        {a.name}
                      </option>
                    ))}
                  </select>
                </Field>
              )}
              <button className="btn remove" onClick={() => update('events', form.events.filter((e) => e.id !== event.id))}>
                Usuń
              </button>
            </div>
          );
        })}
        <div className="actions">
          <button className="btn" onClick={() => update('events', [...form.events, newEvent()])}>
            Dodaj wydarzenie
          </button>
        </div>
      </section>

      <section className="card">
        <h2>Podatek i wypłaty</h2>
        <div className="sim-grid">
          {manual && (
            <Field label="Założenie podatkowe" help="taxAssumption" hint="Stawka od zysku przy wypłacie. To założenie do edycji, nie porada podatkowa.">
              <select value={form.taxMode} onChange={(e) => update('taxMode', e.target.value as TaxMode)}>
                <option value="none">Brak podatku (np. IKE po spełnieniu warunków)</option>
                <option value="regular">Zwykłe konto: {REGULAR_TAX_PERCENT}% od zysku</option>
                <option value="custom">Własna stawka</option>
              </select>
            </Field>
          )}
          {manual && form.taxMode === 'custom' && (
            <Field label="Stawka podatku (%)">
              <input value={form.taxCustom} onChange={(e) => update('taxCustom', e.target.value)} inputMode="decimal" />
            </Field>
          )}
          <Field label="Cel (PLN)" help="goal" hint="Kiedy wartość osiągnie tę kwotę. Opcjonalnie.">
            <input value={form.goal} onChange={(e) => update('goal', e.target.value)} inputMode="decimal" />
          </Field>
          <Field label="Cel liczony na wartości" help="goalBasis">
            <select value={form.goalBasis} onChange={(e) => update('goalBasis', e.target.value as ValueBasis)}>
              {(Object.keys(BASIS_LABELS) as ValueBasis[]).map((key) => (
                <option key={key} value={key}>
                  {BASIS_LABELS[key]}
                </option>
              ))}
            </select>
          </Field>
          <Field label="Roczna wypłata (% portfela)" help="withdrawalRate" hint="Dochód z portfela na koniec horyzontu: rocznie i miesięcznie.">
            <input value={form.withdrawalRate} onChange={(e) => update('withdrawalRate', e.target.value)} inputMode="decimal" />
          </Field>
          <Field label="Jednorazowa wypłata (PLN)" help="oneOff" hint="Z portfela na koniec horyzontu, z podatkiem.">
            <input value={form.withdrawalAmount} onChange={(e) => update('withdrawalAmount', e.target.value)} inputMode="decimal" />
          </Field>
        </div>
        <div className="actions">
          <input
            value={scenarioName}
            onChange={(e) => setScenarioName(e.target.value)}
            placeholder="Nazwa scenariusza"
            aria-label="Nazwa scenariusza"
          />
          <button className="btn" disabled={busy} onClick={saveAsScenario}>
            Zapisz jako scenariusz
          </button>
          <button className="btn primary" disabled={busy} onClick={calculate}>
            {busy ? 'Liczę…' : 'Oblicz prognozę'}
          </button>
        </div>
        {savedNote && <p className="ok small">{savedNote}</p>}
      </section>

      {error && <Notice kind="fail" where="Symulator">{error}</Notice>}
      {result && <Results result={result} basis={basis} onBasis={setBasis} />}
    </>
  );
}

function Results({ result: full, basis, onBasis }: { result: SimulationResponse; basis: ValueBasis; onBasis: (b: ValueBasis) => void }) {
  const { series, ink } = useChartTheme();
  // 'ALL' shows the sum of the accounts; an account id shows that account alone.
  const [view, setView] = useState<'ALL' | number>('ALL');
  const parts = full.start.parts;
  const chosen = view === 'ALL' ? undefined : parts.find((p) => p.accountId === view);

  const result: SimulationResponse = useMemo(() => {
    if (!chosen) {
      return full;
    }
    return {
      ...full,
      start: { ...full.start, initialCapital: chosen.initialCapital, initialCostBasis: chosen.initialCostBasis },
      scenarios: full.scenarios.map((scenario) => {
        const part = scenario.parts.find((p) => p.accountId === chosen.accountId) ?? scenario.parts[0];
        return {
          ...scenario,
          annualReturn: part.annualReturn,
          points: part.points,
          income: part.income,
          withdrawal: part.withdrawal,
          goal: null,
        };
      }),
      sensitivity: [],
    };
  }, [full, chosen]);
  const base = result.scenarios.find((s) => s.name === 'BASE') ?? result.scenarios[0];
  const end = base.points[base.points.length - 1];
  const startPoint = base.points[0];
  const field = BASIS_FIELD[basis];
  const slot = { BASE: 0, CONSERVATIVE: 1, OPTIMISTIC: 2 } as const;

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
        ...result.scenarios.map((scenario) => ({
          name: `${SCENARIO_LABELS[scenario.name]} (${scenario.annualReturn == null ? 'różne stopy kont' : fmtPercent(scenario.annualReturn)})`,
          type: 'line',
          symbol: 'none',
          lineStyle: { width: 2, type: 'dashed', color: series[slot[scenario.name]] },
          itemStyle: { color: series[slot[scenario.name]] },
          data: scenario.points.map((p) => [Date.parse(p.date), Number(p[field])]),
        })),
        {
          name: 'Wpłacone łącznie',
          type: 'line',
          symbol: 'none',
          lineStyle: { width: 2, type: 'solid', color: ink.neutral },
          itemStyle: { color: ink.neutral },
          data: base.points.map((p) => [Date.parse(p.date), Number(p.totalInvested)]),
        },
      ],
    }),
    [result, field, series, ink],
  );

  const yearly = base.points.filter((p) => p.month % 12 === 0 || p.month === base.points.length - 1);
  const rows = yearly.map((p) => [
    fmtDate(p.date),
    fmtMoney(p.totalInvested),
    ...result.scenarios.map((s) => fmtMoney(s.points[p.month][field])),
  ]);

  const pieParts = (() => {
    const invested = Number(end.totalInvested);
    const tax = Number(end.taxIfLiquidated);
    const growth = Number(end.nominalValue) - invested;
    if (growth < 0) {
      return null;
    }
    return [
      { name: 'Wpłacone', value: invested, itemStyle: { color: ink.neutral } },
      { name: 'Przyrost po podatku', value: growth - tax, itemStyle: { color: series[0] } },
      ...(tax > 0 ? [{ name: 'Podatek', value: tax, itemStyle: { color: series[1] } }] : []),
    ];
  })();
  const pie = pieParts && (
    <Chart
      height={300}
      label="Skład wartości na koniec horyzontu"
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
            data: pieParts,
          },
        ],
      }}
    />
  );

  return (
    <>
      <div className="forecast-banner">
        <Help term="forecast">PROGNOZA</Help>: wynik symulacji z założeń, nie dane rzeczywiste. Start: {fmtDate(result.start.startDate)}, kapitał{' '}
        {fmtMoney(result.start.initialCapital)}.
      </div>
      {parts.length > 1 && (
        <div className="sim-row">
          <span className="muted small">Pokaż wynik dla:</span>
          <div className="seg" role="group" aria-label="Widok kont">
            <button className={view === 'ALL' ? 'seg-item active' : 'seg-item'} aria-pressed={view === 'ALL'} onClick={() => setView('ALL')}>
              Razem
            </button>
            {parts.map((part) => (
              <button
                key={part.accountId}
                className={view === part.accountId ? 'seg-item active' : 'seg-item'}
                aria-pressed={view === part.accountId}
                onClick={() => setView(part.accountId ?? 'ALL')}
              >
                {part.name}
              </button>
            ))}
          </div>
        </div>
      )}
      {chosen && (
        <p className="muted small">
          Konto {chosen.name}: wpłata {fmtMoney(chosen.monthlyContribution)} miesięcznie, podatek {fmtPercent(chosen.taxRate)}. Cel i
          wpływ zmiany założeń dotyczą sumy kont, więc w tym widoku ich nie pokazuję.
        </p>
      )}
      {full.notes.map((note) => (
        <p key={note} className="muted small">
          {note}
        </p>
      ))}

      <div className="tiles">
        <Tile label="Wartość na koniec (brutto)" help="gross" value={fmtMoney(end.nominalValue)} sub={`${SCENARIO_LABELS[base.name]} scenariusz`} />
        <Tile label="Po podatku" help="net" value={fmtMoney(end.netValue)} sub={`podatek ${fmtMoney(end.taxIfLiquidated)}`} />
        <Tile label="Realnie po podatku" help="netReal" value={fmtMoney(end.netRealValue)} sub="w dzisiejszych cenach" />
        <Tile label="Wpłacone łącznie" value={fmtMoney(end.totalInvested)} sub={`start ${fmtMoney(startPoint.nominalValue)}`} />
        <Tile
          label="Przyrost (brutto)"
          help="growth"
          value={fmtMoney(end.growth)}
          tone={signClass(end.growth)}
          sub="wartość minus wpłaty"
        />
      </div>

      <ChartCard
        title="Prognoza wartości"
        help="forecast"
        subtitle="Linie przerywane to prognoza. Szara linia ciągła to łączne wpłaty."
        controls={
          <label className="inline">
            Wartość
            <select value={basis} onChange={(e) => onBasis(e.target.value as ValueBasis)}>
              {(Object.keys(BASIS_LABELS) as ValueBasis[]).map((key) => (
                <option key={key} value={key}>
                  {BASIS_LABELS[key]}
                </option>
              ))}
            </select>
          </label>
        }
        table={{ headers: ['Stan na', 'Wpłacone', ...result.scenarios.map((s) => SCENARIO_LABELS[s.name])], rows }}
        pie={pie ?? undefined}
      >
        <Chart option={option} height={320} anchor="start" label="Prognoza wartości portfela" />
      </ChartCard>

      <section className="card">
        <h2>Podsumowanie scenariuszy</h2>
        <table>
          <thead>
            <tr>
              <th>Scenariusz</th>
              <th className="num">Stopa</th>
              <th className="num">Brutto<Help term="gross" /></th>
              <th className="num">Podatek</th>
              <th className="num">Po podatku<Help term="net" /></th>
              <th className="num">Realnie po podatku<Help term="netReal" /></th>
            </tr>
          </thead>
          <tbody>
            {result.scenarios.map((s) => {
              const last = s.points[s.points.length - 1];
              return (
                <tr key={s.name}>
                  <td>{SCENARIO_LABELS[s.name]}</td>
                  <td className="num">{s.annualReturn == null ? 'różne' : fmtPercent(s.annualReturn)}</td>
                  <td className="num">{fmtMoney(last.nominalValue)}</td>
                  <td className="num">{fmtMoney(last.taxIfLiquidated)}</td>
                  <td className="num">{fmtMoney(last.netValue)}</td>
                  <td className="num">{fmtMoney(last.netRealValue)}</td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </section>

      <Goal scenarios={result.scenarios} />
      <Income scenarios={result.scenarios} />

      {result.sensitivity.length > 0 && (
        <section className="card">
          <h2>
            Wpływ zmiany założeń
            <Help term="sensitivity" />
          </h2>
          <p className="muted small">Zmiana wartości nominalnej (brutto) na koniec horyzontu w scenariuszu bazowym.</p>
          <table>
            <thead>
              <tr>
                <th>Zmiana</th>
                <th className="num">Wynik</th>
                <th className="num">Różnica</th>
              </tr>
            </thead>
            <tbody>
              {result.sensitivity.map((item) => (
                <tr key={item.label}>
                  <td>{item.label}</td>
                  <td className="num">{fmtMoney(item.variantFinal)}</td>
                  <td className={`num ${signClass(item.difference)}`}>{fmtMoney(item.difference)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </section>
      )}
    </>
  );
}

function Goal({ scenarios }: { scenarios: SimScenario[] }) {
  const withGoal = scenarios.filter((s) => s.goal);
  if (withGoal.length === 0) {
    return null;
  }
  const goal = withGoal[0].goal!;
  return (
    <section className="card">
      <h2>
        Kiedy osiągnę cel
        <Help term="goal" />
      </h2>
      <p className="muted small">
        Cel {fmtMoney(goal.amount)}, liczony na wartości: {BASIS_LABELS[goal.basis].toLowerCase()}.
      </p>
      <table>
        <tbody>
          {withGoal.map((s) => (
            <tr key={s.name}>
              <td>{SCENARIO_LABELS[s.name]}</td>
              <td className="num">
                {s.goal!.month == null
                  ? 'Nie w tym horyzoncie'
                  : `${fmtDate(s.goal!.date)} (po ${Math.floor(s.goal!.month / 12)} l. ${s.goal!.month % 12} mies.)`}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  );
}

function Income({ scenarios }: { scenarios: SimScenario[] }) {
  const withIncome = scenarios.filter((s) => s.income);
  const withWithdrawal = scenarios.filter((s) => s.withdrawal);
  if (withIncome.length === 0 && withWithdrawal.length === 0) {
    return null;
  }
  return (
    <section className="card">
      <h2>Wypłaty z portfela na koniec horyzontu</h2>
      {withIncome.length > 0 && (
        <>
          <p className="muted small">
            Dochód przy wskazanej rocznej stopie wypłaty, jako migawka jednego roku. Nie modeluje wyczerpywania portfela.
          </p>
          <table>
            <thead>
              <tr>
                <th>Scenariusz</th>
                <th className="num">Rocznie brutto</th>
                <th className="num">Podatek</th>
                <th className="num">Rocznie netto</th>
                <th className="num">Miesięcznie brutto</th>
                <th className="num">Miesięcznie netto</th>
              </tr>
            </thead>
            <tbody>
              {withIncome.map((s) => (
                <tr key={s.name}>
                  <td>{SCENARIO_LABELS[s.name]}</td>
                  <td className="num">{fmtMoney(s.income!.annualGross)}</td>
                  <td className="num">{fmtMoney(s.income!.annualTax)}</td>
                  <td className="num">{fmtMoney(s.income!.annualNet)}</td>
                  <td className="num">{fmtMoney(s.income!.monthlyGross)}</td>
                  <td className="num">{fmtMoney(s.income!.monthlyNet)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
      {withWithdrawal.length > 0 && (
        <>
          <p className="muted small">Jednorazowa wypłata, podatek liczony proporcjonalnie do udziału zysku w portfelu.</p>
          <table>
            <thead>
              <tr>
                <th>Scenariusz</th>
                <th className="num">Brutto<Help term="gross" /></th>
                <th className="num">Podatek</th>
                <th className="num">Netto</th>
              </tr>
            </thead>
            <tbody>
              {withWithdrawal.map((s) => (
                <tr key={s.name}>
                  <td>{SCENARIO_LABELS[s.name]}</td>
                  <td className="num">{fmtMoney(s.withdrawal!.gross)}</td>
                  <td className="num">{fmtMoney(s.withdrawal!.tax)}</td>
                  <td className="num">{fmtMoney(s.withdrawal!.net)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
    </section>
  );
}