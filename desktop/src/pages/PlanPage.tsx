import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import {
  fetchPortfolio,
  fetchSetting,
  runPlanVsActual,
  saveSetting,
  type Portfolio,
  type PlanVsActualResponse,
} from '../api';
import { useChartTheme } from '../charts/chartTheme';
import Chart from '../charts/Chart';
import ChartCard from '../components/ChartCard';
import Notice from '../components/Notice';
import Tile from '../components/Tile';
import { fmtDate, fmtMoney, fmtPercent, signClass } from '../format';
import Help from '../help/Help';
import type { TermKey } from '../help/glossary';

type Props = { onNavigate: (page: string) => void };

const SETTING_KEY = 'plan.form';

type FormState = {
  account: string; // 'ALL' or an account id
  baseline: string; // '' = the earliest import
  monthly: string;
  indexation: string;
  ret: string;
  fee: string;
};

const DEFAULT_FORM: FormState = { account: 'ALL', baseline: '', monthly: '0', indexation: '0', ret: '7', fee: '0' };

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

function numberOf(text: string, label: string): number | null {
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

const percent = (text: string, label: string): string | null => {
  const value = numberOf(text, label);
  return value == null ? null : (value / 100).toFixed(6);
};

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

function ahead(months: number | null): string {
  if (months == null) {
    return 'poza horyzontem planu';
  }
  if (months === 0) {
    return 'dokładnie według planu';
  }
  const years = Math.floor(Math.abs(months) / 12);
  const rest = Math.abs(months) % 12;
  const text = [years > 0 ? `${years} l.` : '', rest > 0 ? `${rest} mies.` : ''].filter(Boolean).join(' ');
  return months > 0 ? `${text} przed planem` : `${text} za planem`;
}

/** The plan is a forecast from assumptions; the other line is real valuations from imports. Nothing is invented between them. */
export default function PlanPage({ onNavigate }: Props) {
  const [portfolio, setPortfolio] = useState<Portfolio | null>(null);
  const [form, setForm] = useState<FormState>(DEFAULT_FORM);
  const [loaded, setLoaded] = useState(false);
  const [result, setResult] = useState<PlanVsActualResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [note, setNote] = useState<string | null>(null);
  const saveTimer = useRef<number | undefined>(undefined);

  useEffect(() => {
    Promise.all([fetchPortfolio(), fetchSetting(SETTING_KEY)])
      .then(([p, stored]) => {
        setPortfolio(p);
        setForm(parseForm(stored));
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

  /** Takes return, indexation and costs from the simulator's last form, and the monthly amount of its accounts. */
  const loadFromSimulator = async () => {
    setNote(null);
    try {
      const stored = await fetchSetting('simulator.form');
      if (!stored) {
        setNote('Symulator nie ma jeszcze zapisanych założeń.');
        return;
      }
      const sim = JSON.parse(stored) as {
        ret?: string;
        indexation?: string;
        fee?: string;
        monthly?: string;
        mode?: string;
        accounts?: Record<string, { selected?: boolean; monthly?: string }>;
      };
      const accountsTotal = Object.values(sim.accounts ?? {})
        .filter((a) => a.selected)
        .reduce((sum, a) => sum + (Number((a.monthly ?? '0').replace(',', '.')) || 0), 0);
      const monthly = sim.mode === 'MANUAL' ? sim.monthly ?? '0' : String(accountsTotal);
      setForm((current) => {
        const next = { ...current, ret: sim.ret ?? current.ret, indexation: sim.indexation ?? current.indexation, fee: sim.fee ?? current.fee, monthly };
        saveSetting(SETTING_KEY, JSON.stringify(next)).catch(() => undefined);
        return next;
      });
      setNote('Wczytano założenia z ostatniego formularza Symulatora.');
    } catch {
      setNote('Nie udało się odczytać założeń Symulatora.');
    }
  };

  const calculate = async () => {
    setError(null);
    setBusy(true);
    try {
      setResult(
        await runPlanVsActual({
          accountId: form.account === 'ALL' ? null : Number(form.account),
          baselineDate: form.baseline === '' ? null : form.baseline,
          monthlyContribution: numberOf(form.monthly, 'Wpłata miesięczna') == null ? '0' : String(numberOf(form.monthly, 'Wpłata miesięczna')),
          contributionGrowth: percent(form.indexation, 'Wzrost wpłat'),
          annualReturn: percent(form.ret, 'Stopa zwrotu'),
          annualFee: percent(form.fee, 'Koszty'),
        }),
      );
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
  if (accounts.length === 0) {
    return (
      <p className="muted">
        Brak zaimportowanego portfela.{' '}
        <button className="link" onClick={() => onNavigate('import')}>
          Zaimportuj raport
        </button>
        , a potem wróć tu porównać plan z rzeczywistością.
      </p>
    );
  }

  return (
    <>
      <p className="muted small">
        <Help term="planVsActual">Plan kontra rzeczywistość</Help>: plan startuje od prawdziwej wartości z wybranego importu i rośnie według założeń poniżej. Jest
        porównywany z prawdziwymi wycenami z kolejnych importów. To narzędzie edukacyjne, a nie porada inwestycyjna.
      </p>

      <section className="card">
        <h2>Założenia planu</h2>
        <div className="sim-grid">
          <Field label="Konto">
            <select value={form.account} onChange={(e) => update('account', e.target.value)}>
              <option value="ALL">Wszystkie konta razem</option>
              {accounts.map((account) => (
                <option key={account.id} value={String(account.id)}>
                  {account.name}
                </option>
              ))}
            </select>
          </Field>
          <Field label="Punkt startowy" hint="Data importu, od której liczymy plan. Lista pojawia się po pierwszym obliczeniu.">
            <select value={form.baseline} onChange={(e) => update('baseline', e.target.value)}>
              <option value="">Najwcześniejszy import</option>
              {(result?.availableBaselines ?? (form.baseline ? [form.baseline] : [])).map((date) => (
                <option key={date} value={date}>
                  {fmtDate(date)}
                </option>
              ))}
            </select>
          </Field>
          <Field label="Wpłata miesięczna w planie (PLN)">
            <input value={form.monthly} onChange={(e) => update('monthly', e.target.value)} inputMode="decimal" />
          </Field>
          <Field label="Roczny wzrost wpłat (%)" help="indexation" hint="0 = stała kwota.">
            <input value={form.indexation} onChange={(e) => update('indexation', e.target.value)} inputMode="decimal" />
          </Field>
          <Field label="Stopa zwrotu planu rocznie (%)" help="annualReturn">
            <input value={form.ret} onChange={(e) => update('ret', e.target.value)} inputMode="decimal" />
          </Field>
          <Field label="Koszty rocznie (%)" help="fee">
            <input value={form.fee} onChange={(e) => update('fee', e.target.value)} inputMode="decimal" />
          </Field>
        </div>
        <div className="actions">
          <button className="btn" onClick={loadFromSimulator}>
            Wczytaj z Symulatora
          </button>
          <button className="btn primary" disabled={busy} onClick={calculate}>
            {busy ? 'Liczę…' : 'Porównaj'}
          </button>
        </div>
        {note && <p className="muted small">{note}</p>}
      </section>

      {error && <Notice kind="fail" where="Plan i rzeczywistość">{error}</Notice>}
      {result && <Results result={result} />}
    </>
  );
}

function Results({ result }: { result: PlanVsActualResponse }) {
  const { series, ink } = useChartTheme();
  const latest = result.latest;

  const option = useMemo(() => {
    const start = [Date.parse(result.baseline.date), Number(result.baseline.value)];
    return {
      animation: false,
      textStyle: { fontFamily: 'Segoe UI, system-ui, sans-serif' },
      grid: { left: 8, right: 24, top: 16, bottom: 40, containLabel: true },
      legend: { bottom: 0, textStyle: { color: ink.secondary }, icon: 'roundRect', itemWidth: 12, itemHeight: 12 },
      tooltip: { trigger: 'axis', valueFormatter: (v: number) => money(v) },
      xAxis: { type: 'time', axisLine: { lineStyle: { color: ink.axis } }, axisLabel: { color: ink.secondary }, splitLine: { show: false } },
      yAxis: { type: 'value', scale: true, axisLabel: { color: ink.secondary }, splitLine: { lineStyle: { color: ink.grid } } },
      series: [
        {
          name: 'Plan (prognoza)',
          type: 'line',
          symbol: 'none',
          lineStyle: { width: 2, type: 'dashed', color: series[0] },
          itemStyle: { color: series[0] },
          data: [start, ...result.points.map((p) => [Date.parse(p.date), Number(p.planned)])],
        },
        {
          name: 'Rzeczywistość (wyceny z importów)',
          type: 'line',
          symbol: 'circle',
          symbolSize: 8,
          lineStyle: { width: 2, type: 'solid', color: series[2] },
          itemStyle: { color: series[2], borderColor: ink.surface, borderWidth: 2 },
          data: [start, ...result.points.map((p) => [Date.parse(p.date), Number(p.actual)])],
        },
      ],
    };
  }, [result, series, ink]);

  const rows = result.points.map((p) => [
    fmtDate(p.date),
    fmtMoney(p.actual),
    fmtMoney(p.planned),
    fmtMoney(p.difference),
    p.monthsAhead == null ? '—' : String(p.monthsAhead),
    fmtMoney(p.actualContributions),
    fmtMoney(p.plannedContributions),
    fmtMoney(p.marketEffect),
  ]);

  return (
    <>
      <div className="forecast-banner">
        <Help term="forecast">PROGNOZA</Help> kontra dane rzeczywiste. Start: {fmtDate(result.baseline.date)}, wartość {fmtMoney(result.baseline.value)}. Ostatni
        punkt: {fmtDate(latest.date)}.
      </div>
      {result.notes.map((note) => (
        <p key={note} className="muted small">
          {note}
        </p>
      ))}

      <div className="tiles">
        <Tile label="Rzeczywista wartość" value={fmtMoney(latest.actual)} sub={`z dnia ${fmtDate(latest.date)}`} />
        <Tile label="Według planu" value={fmtMoney(latest.planned)} sub={`po ${latest.monthsSinceBaseline} mies.`} />
        <Tile
          label="Różnica"
          value={fmtMoney(latest.difference)}
          tone={signClass(latest.difference)}
          sub={latest.differenceRatio == null ? undefined : fmtPercent(latest.differenceRatio)}
        />
        <Tile
          label="Przed / za planem"
          help="monthsAhead"
          value={latest.monthsAhead == null ? '—' : `${latest.monthsAhead > 0 ? '+' : ''}${latest.monthsAhead} mies.`}
          tone={latest.monthsAhead == null ? '' : latest.monthsAhead > 0 ? 'ok' : latest.monthsAhead < 0 ? 'fail' : ''}
          sub={ahead(latest.monthsAhead)}
        />
        <Tile
          label="Efekt rynku"
          help="marketEffect"
          value={fmtMoney(latest.marketEffect)}
          tone={signClass(latest.marketEffect)}
          sub="bez wpływu różnicy we wpłatach"
        />
      </div>

      <ChartCard
        title="Plan i rzeczywistość"
        help="planVsActual"
        subtitle="Linia przerywana to plan. Punkty to prawdziwe wyceny z importów. Między punktami nic nie jest dorysowane."
        table={{
          headers: ['Data', 'Rzeczywistość', 'Plan', 'Różnica', 'Miesiące (przed +)', 'Wpłaty rzeczywiste', 'Wpłaty w planie', 'Efekt rynku'],
          rows,
        }}
      >
        <Chart option={option} height={320} label="Plan kontra rzeczywistość" />
      </ChartCard>
    </>
  );
}
