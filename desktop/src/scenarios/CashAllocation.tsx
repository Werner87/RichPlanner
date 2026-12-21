import Notice from '../components/Notice';
import { useEffect, useMemo, useRef, useState } from 'react';
import {
  fetchInstruments,
  fetchPortfolio,
  fetchSetting,
  runSimulation,
  saveSetting,
  type Instrument,
  type Portfolio,
  type SimulationResponse,
  type ValueBasis,
} from '../api';
import { useChartTheme } from '../charts/chartTheme';
import Chart from '../charts/Chart';
import ChartCard from '../components/ChartCard';
import Help from '../help/Help';
import { fmtDate, fmtMoney, signClass } from '../format';
import { BASIS_FIELD, BASIS_LABELS, REGULAR_TAX_PERCENT, type TaxMode } from '../simulator/form';
import {
  CASH_SETTING_KEY,
  DEFAULT_CASH_FORM,
  generateOptions,
  parseCashForm,
  toRequests,
  type CashForm,
  type CashOption,
} from './cash';

type Outcome = { option: CashOption; response: SimulationResponse };

const money = (value: number) => fmtMoney(String(value));

/** Compares what the same idle money could become under different choices. A forecast, not real data. */
export default function CashAllocation() {
  const [portfolio, setPortfolio] = useState<Portfolio | null>(null);
  const [instruments, setInstruments] = useState<Instrument[]>([]);
  const [form, setForm] = useState<CashForm>(DEFAULT_CASH_FORM);
  const [loaded, setLoaded] = useState(false);
  const [outcomes, setOutcomes] = useState<Outcome[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [basis, setBasis] = useState<ValueBasis>('NET_REAL');
  const saveTimer = useRef<number | undefined>(undefined);

  useEffect(() => {
    Promise.all([fetchPortfolio(), fetchInstruments(), fetchSetting(CASH_SETTING_KEY)])
      .then(([p, i, stored]) => {
        const saved = parseCashForm(stored);
        const withCash = p.accounts.find((a) => Number(a.cash) > 0) ?? p.accounts[0];
        const accountId = p.accounts.some((a) => String(a.id) === saved.accountId) ? saved.accountId : String(withCash?.id ?? '');
        const base: CashForm = {
          ...saved,
          accountId,
          source: p.accounts.length === 0 ? 'MANUAL' : saved.source,
        };
        setPortfolio(p);
        setInstruments(i);
        setForm(base.options.length === 0 ? { ...base, options: generateOptions(base, p.accounts, i) } : base);
        setLoaded(true);
      })
      .catch((e: Error) => setError(e.message));
  }, []);

  const update = (patch: Partial<CashForm>) =>
    setForm((current) => {
      const next = { ...current, ...patch };
      window.clearTimeout(saveTimer.current);
      saveTimer.current = window.setTimeout(() => {
        saveSetting(CASH_SETTING_KEY, JSON.stringify(next)).catch(() => undefined);
      }, 500);
      return next;
    });

  const accounts = portfolio?.accounts ?? [];
  const account = accounts.find((a) => String(a.id) === form.accountId);

  const amount = (): number => {
    if (form.source === 'ACCOUNT') {
      if (!account) {
        throw new Error('Wybierz konto.');
      }
      return Number(account.cash);
    }
    const value = Number(form.amount.trim().replace(/\s/g, '').replace(',', '.'));
    if (form.amount.trim() === '' || !Number.isFinite(value)) {
      throw new Error('Kwota: wpisz liczbę.');
    }
    return value;
  };

  const calculate = async () => {
    setError(null);
    setBusy(true);
    try {
      const requests = toRequests(form, amount());
      const responses = await Promise.all(requests.map((r) => runSimulation(r.request)));
      setOutcomes(requests.map((r, i) => ({ option: r.option, response: responses[i] })));
    } catch (e) {
      setOutcomes(null);
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  const changeOption = (key: string, patch: Partial<CashOption>) =>
    update({ options: form.options.map((o) => (o.key === key ? { ...o, ...patch } : o)) });

  if (!loaded) {
    return error ? <p className="fail">{error}</p> : <p className="muted">Wczytywanie…</p>;
  }

  return (
    <>
      <p className="muted small">
        Porównanie, co mogą dać te same wolne środki, gdy je zatrzymasz albo zainwestujesz w wybrany instrument. To prognoza z
        założeń, a nie dane rzeczywiste: niczego nie kupuje ani nie zmienia w portfelu. Nie jest poradą inwestycyjną.
      </p>

      <section className="card">
        <h2>Skąd kwota</h2>
        <div className="seg" role="group" aria-label="Źródło kwoty">
          <button
            className={form.source === 'ACCOUNT' ? 'seg-item active' : 'seg-item'}
            disabled={accounts.length === 0}
            onClick={() => update({ source: 'ACCOUNT' })}
          >
            Gotówka z mojego konta
          </button>
          <button className={form.source === 'MANUAL' ? 'seg-item active' : 'seg-item'} onClick={() => update({ source: 'MANUAL' })}>
            Wpiszę kwotę
          </button>
        </div>
        <div className="sim-grid">
          {form.source === 'ACCOUNT' ? (
            <label className="sim-field">
              Konto
              <select value={form.accountId} onChange={(e) => update({ accountId: e.target.value })}>
                {accounts.map((a) => (
                  <option key={a.id} value={a.id}>
                    {a.name}: gotówka {fmtMoney(a.cash)}
                  </option>
                ))}
              </select>
              {account && Number(account.cash) <= 0 && <span className="hint">To konto nie ma wolnej gotówki. Wybierz inne albo wpisz kwotę.</span>}
            </label>
          ) : (
            <label className="sim-field">
              Kwota (PLN)
              <input value={form.amount} onChange={(e) => update({ amount: e.target.value })} inputMode="decimal" />
            </label>
          )}
          <label className="sim-field">
            Horyzont (lata)
            <input value={form.years} onChange={(e) => update({ years: e.target.value })} inputMode="decimal" />
          </label>
          <label className="sim-field">
            Inflacja rocznie (%)
            <input value={form.inflation} onChange={(e) => update({ inflation: e.target.value })} inputMode="decimal" />
          </label>
        </div>
      </section>

      <section className="card">
        <h2>
          Opcje do porównania
          <Help term="cashOptions" />
        </h2>
        <p className="muted small">
          Stopa zwrotu to oczekiwany zwrot w złotych. Dla instrumentu w dolarach powinna obejmować też zmianę kursu USD/PLN, bo
          symulator liczy wszystko w złotych. Koszty to roczny koszt instrumentu (np. TER z karty instrumentu).
        </p>
        <table>
          <thead>
            <tr>
              <th>Opcja</th>
              <th>Zwrot rocznie (%)<Help term="annualReturn" /></th>
              <th>Koszty rocznie (%)<Help term="fee" /></th>
              <th>Podatek<Help term="taxAssumption" /></th>
              <th />
            </tr>
          </thead>
          <tbody>
            {form.options.map((option) => (
              <tr key={option.key}>
                <td>
                  <input value={option.label} onChange={(e) => changeOption(option.key, { label: e.target.value })} aria-label="Nazwa opcji" />
                </td>
                <td>
                  <input className="narrow" value={option.ret} onChange={(e) => changeOption(option.key, { ret: e.target.value })} inputMode="decimal" aria-label="Zwrot rocznie" />
                </td>
                <td>
                  <input className="narrow" value={option.fee} onChange={(e) => changeOption(option.key, { fee: e.target.value })} inputMode="decimal" aria-label="Koszty rocznie" />
                </td>
                <td>
                  <select value={option.taxMode} onChange={(e) => changeOption(option.key, { taxMode: e.target.value as TaxMode })} aria-label="Podatek">
                    <option value="none">Brak (np. IKE)</option>
                    <option value="regular">{REGULAR_TAX_PERCENT}% od zysku</option>
                    <option value="custom">Własna stawka</option>
                  </select>
                  {option.taxMode === 'custom' && (
                    <input className="narrow" value={option.taxCustom} onChange={(e) => changeOption(option.key, { taxCustom: e.target.value })} inputMode="decimal" aria-label="Stawka podatku w procentach" />
                  )}
                </td>
                <td>
                  <button className="btn remove small-btn" onClick={() => update({ options: form.options.filter((o) => o.key !== option.key) })}>
                    Usuń
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        <div className="sim-row">
          <button
            className="btn small-btn"
            onClick={() =>
              update({
                options: [
                  ...form.options,
                  { key: `custom:${Date.now()}`, label: 'Własna opcja', ret: form.etfReturn, fee: '0', taxMode: 'regular', taxCustom: REGULAR_TAX_PERCENT },
                ],
              })
            }
          >
            Dodaj własną opcję
          </button>
          <button className="btn ghost small-btn" onClick={() => update({ options: generateOptions(form, accounts, instruments) })}>
            Wygeneruj z portfela
          </button>
          <label className="inline">
            Proponowany zwrot instrumentu (%)
            <input value={form.etfReturn} onChange={(e) => update({ etfReturn: e.target.value })} inputMode="decimal" />
          </label>
        </div>
        <div className="actions">
          <button className="btn primary" disabled={busy} onClick={calculate}>
            {busy ? 'Liczę…' : 'Porównaj'}
          </button>
        </div>
      </section>

      {error && <Notice kind="fail" where="Wolne środki">{error}</Notice>}
      {outcomes && <CashResults outcomes={outcomes} basis={basis} onBasis={setBasis} />}
    </>
  );
}

function CashResults({ outcomes, basis, onBasis }: { outcomes: Outcome[]; basis: ValueBasis; onBasis: (b: ValueBasis) => void }) {
  const { series, ink } = useChartTheme();
  const field = BASIS_FIELD[basis];
  const first = outcomes[0].response;

  const option = useMemo(
    () => ({
      animation: false,
      textStyle: { fontFamily: 'Segoe UI, system-ui, sans-serif' },
      grid: { left: 8, right: 24, top: 16, bottom: 40, containLabel: true },
      legend: { bottom: 0, textStyle: { color: ink.secondary }, icon: 'roundRect', itemWidth: 12, itemHeight: 12 },
      tooltip: { trigger: 'axis', valueFormatter: (v: number) => money(v) },
      xAxis: { type: 'time', axisLine: { lineStyle: { color: ink.axis } }, axisLabel: { color: ink.secondary }, splitLine: { show: false } },
      yAxis: { type: 'value', axisLabel: { color: ink.secondary }, splitLine: { lineStyle: { color: ink.grid } } },
      series: outcomes.map((outcome, i) => ({
        name: outcome.option.label,
        type: 'line',
        symbol: 'none',
        lineStyle: { width: 2, type: 'dashed', color: series[i % series.length] },
        itemStyle: { color: series[i % series.length] },
        data: outcome.response.scenarios[0].points.map((p) => [Date.parse(p.date), Number(p[field])]),
      })),
    }),
    [outcomes, field, series, ink],
  );

  const points = first.scenarios[0].points;
  const rows = points
    .filter((p) => p.month % 12 === 0 || p.month === points.length - 1)
    .map((p) => [fmtDate(p.date), ...outcomes.map((o) => fmtMoney(o.response.scenarios[0].points[p.month][field]))]);

  const reference = outcomes[0].response.scenarios[0].points.at(-1)!;

  return (
    <>
      <div className="forecast-banner">
        <Help term="forecast">PROGNOZA</Help>: wynik symulacji z założeń, nie dane rzeczywiste. Kwota: {fmtMoney(first.start.initialCapital)}, start {fmtDate(first.start.startDate)}.
      </div>
      <ChartCard
        title="Wolne środki: porównanie opcji"
        subtitle="Linie przerywane to prognoza dla tej samej kwoty w każdej opcji."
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
        table={{ headers: ['Stan na', ...outcomes.map((o) => o.option.label)], rows }}
      >
        <Chart option={option} height={320} anchor="start" label="Porównanie opcji dla wolnych środków" />
      </ChartCard>

      <section className="card">
        <h2>Wynik na koniec horyzontu</h2>
        <p className="muted small">Różnica jest liczona względem pierwszej opcji na liście, na wartości po podatku.</p>
        <table>
          <thead>
            <tr>
              <th>Opcja</th>
              <th className="num">Brutto<Help term="gross" /></th>
              <th className="num">Podatek</th>
              <th className="num">Po podatku<Help term="net" /></th>
              <th className="num">Realnie po podatku<Help term="netReal" /></th>
              <th className="num">Różnica po podatku</th>
            </tr>
          </thead>
          <tbody>
            {outcomes.map((o) => {
              const end = o.response.scenarios[0].points.at(-1)!;
              const diff = String(Number(end.netValue) - Number(reference.netValue));
              return (
                <tr key={o.option.key}>
                  <td>{o.option.label}</td>
                  <td className="num">{fmtMoney(end.nominalValue)}</td>
                  <td className="num">{fmtMoney(end.taxIfLiquidated)}</td>
                  <td className="num">{fmtMoney(end.netValue)}</td>
                  <td className="num">{fmtMoney(end.netRealValue)}</td>
                  <td className={`num ${signClass(diff)}`}>{o === outcomes[0] ? '—' : fmtMoney(diff)}</td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </section>
    </>
  );
}