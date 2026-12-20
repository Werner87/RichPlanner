import { useMemo, useState, type ReactNode } from 'react';
import type { CapitalHistory, HistoryEntry, Holding, Portfolio, PortfolioHistory } from '../api';
import { SERIES_COUNT, useChartTheme } from '../charts/chartTheme';
import Chart from '../charts/Chart';
import ChartCard from '../components/ChartCard';
import Tile from '../components/Tile';
import Help from '../help/Help';
import type { TermKey } from '../help/glossary';
import { fmtDate, fmtMoney, fmtPercent, isZero, signClass } from '../format';
import { buildGrowth, type TimePoint } from './growth';
import type { WidgetId } from './layout';

export type DashboardData = {
  portfolio: Portfolio;
  history: PortfolioHistory;
  capital: CapitalHistory;
  imports: HistoryEntry[];
};

export type WidgetDef = {
  title: string;
  description: string;
  /** Charts and tables take two grid columns, tiles one. */
  wide: boolean;
  render: (data: DashboardData) => ReactNode;
};

const DAY_MS = 24 * 60 * 60 * 1000;
const STALE_AFTER_DAYS = 31;

/** Holdings of every account, merged per instrument. */
function mergedHoldings(portfolio: Portfolio): Holding[] {
  const byInstrument = new Map<number, Holding>();
  for (const account of portfolio.accounts) {
    for (const holding of account.holdings) {
      const known = byInstrument.get(holding.instrumentId);
      byInstrument.set(
        holding.instrumentId,
        known
          ? {
              ...known,
              volume: String(Number(known.volume) + Number(holding.volume)),
              value: String(Number(known.value) + Number(holding.value)),
              netProfit:
                known.netProfit == null && holding.netProfit == null
                  ? null
                  : String(Number(known.netProfit ?? 0) + Number(holding.netProfit ?? 0)),
            }
          : holding,
      );
    }
  }
  return [...byInstrument.values()].sort((a, b) => Number(b.value) - Number(a.value));
}

const money = (value: number) => fmtMoney(String(value));

type Slice = { name: string; value: number; color: string };

/** Pie of parts of a whole; the slices keep the colours of the other views of the same data. */
function pieOption(slices: Slice[], total: number, ink: { primary: string; secondary: string; surface: string }) {
  return {
    animation: false,
    textStyle: { fontFamily: 'Segoe UI, system-ui, sans-serif' },
    legend: { bottom: 0, textStyle: { color: ink.secondary }, icon: 'roundRect', itemWidth: 12, itemHeight: 12 },
    tooltip: {
      trigger: 'item',
      formatter: (p: { name: string; value: number }) =>
        `${p.name}<br/>${money(p.value)} (${fmtPercent(String(p.value / total))})`,
    },
    series: [
      {
        type: 'pie',
        radius: ['38%', '68%'],
        center: ['50%', '45%'],
        minAngle: 3,
        data: slices.map((slice) => ({
          name: slice.name,
          value: slice.value,
          itemStyle: { color: slice.color, borderColor: ink.surface, borderWidth: 2 },
        })),
        label: {
          color: ink.primary,
          formatter: (p: { name: string; value: number }) => `${p.name} ${fmtPercent(String(p.value / total))}`,
        },
        labelLine: { lineStyle: { color: ink.secondary } },
      },
    ],
  };
}

function Allocation({ portfolio }: { portfolio: Portfolio }) {
  const { series, ink } = useChartTheme();
  const holdings = mergedHoldings(portfolio);
  const cash = Number(portfolio.totals.cash);
  const total = Number(portfolio.totals.netWorth);

  // A stable colour per instrument (by id, not by size), the rest folded into "Pozostałe".
  const ids = [...new Set(holdings.map((h) => h.instrumentId))].sort((a, b) => a - b);
  const slot = (id: number) => ids.indexOf(id);
  const shown = holdings.filter((h) => slot(h.instrumentId) < SERIES_COUNT);
  const folded = holdings.filter((h) => slot(h.instrumentId) >= SERIES_COUNT);

  const parts = [
    ...shown.map((h) => ({ name: h.ticker, value: Number(h.value), color: series[slot(h.instrumentId)] })),
    ...(folded.length > 0
      ? [{ name: 'Pozostałe', value: folded.reduce((sum, h) => sum + Number(h.value), 0), color: ink.neutral }]
      : []),
    { name: 'Gotówka', value: cash, color: ink.neutral },
  ].filter((part) => part.value > 0);

  const option = {
    animation: false,
    textStyle: { fontFamily: 'Segoe UI, system-ui, sans-serif' },
    grid: { left: 8, right: 8, top: 8, bottom: 56 },
    legend: { bottom: 0, textStyle: { color: ink.secondary }, icon: 'roundRect', itemWidth: 12, itemHeight: 12 },
    tooltip: {
      trigger: 'item',
      formatter: (p: { seriesName: string; value: number }) =>
        `${p.seriesName}<br/>${money(p.value)} (${fmtPercent(String(p.value / total))})`,
    },
    xAxis: { type: 'value', max: total, show: false },
    yAxis: { type: 'category', data: ['Majątek'], show: false },
    series: parts.map((part) => ({
      name: part.name,
      type: 'bar',
      stack: 'total',
      barWidth: 40,
      data: [part.value],
      itemStyle: { color: part.color, borderColor: ink.surface, borderWidth: 2 },
      label: {
        show: part.value / total > 0.08,
        formatter: fmtPercent(String(part.value / total)),
        color: '#ffffff',
        fontWeight: 600,
      },
    })),
  };

  return (
    <ChartCard
      title="Struktura majątku"
      subtitle="Udział pozycji i gotówki w wartości majątku."
      pie={<Chart option={pieOption(parts, total, ink)} height={300} label="Struktura majątku w formie kołowej" />}
      table={{
        headers: ['Składnik', 'Wartość', 'Udział'],
        rows: parts.map((part) => [part.name, money(part.value), fmtPercent(String(part.value / total))]),
      }}
    >
      <Chart option={option} height={150} label="Struktura majątku: pozycje i gotówka" />
    </ChartCard>
  );
}

function Accounts({ portfolio }: { portfolio: Portfolio }) {
  const { series, ink } = useChartTheme();
  const accounts = portfolio.accounts;
  const option = {
    animation: false,
    textStyle: { fontFamily: 'Segoe UI, system-ui, sans-serif' },
    grid: { left: 8, right: 80, top: 8, bottom: 8, containLabel: true },
    tooltip: { trigger: 'item', formatter: (p: { name: string; value: number }) => `${p.name}<br/>${money(p.value)}` },
    xAxis: { type: 'value', show: false },
    yAxis: {
      type: 'category',
      inverse: true,
      data: accounts.map((a) => a.name),
      axisLine: { lineStyle: { color: ink.axis } },
      axisTick: { show: false },
      axisLabel: { color: ink.secondary },
    },
    series: [
      {
        type: 'bar',
        barWidth: 22,
        data: accounts.map((a) => Number(a.netWorth)),
        itemStyle: { color: series[0], borderRadius: [0, 4, 4, 0] },
        label: { show: true, position: 'right', color: ink.primary, formatter: (p: { value: number }) => money(p.value) },
      },
    ],
  };
  return (
    <ChartCard
      title="Wartość według kont"
      pie={
        <Chart
          option={pieOption(
            accounts.map((a, i) => ({ name: a.name, value: Number(a.netWorth), color: series[i % SERIES_COUNT] })),
            Number(portfolio.totals.netWorth),
            ink,
          )}
          height={300}
          label="Wartość według kont w formie kołowej"
        />
      }
      table={{
        headers: ['Konto', 'Wartość'],
        rows: accounts.map((a) => [a.name, fmtMoney(a.netWorth)]),
      }}
    >
      <Chart option={option} height={Math.max(110, accounts.length * 56)} label="Wartość majątku według kont" />
    </ChartCard>
  );
}

function History({ history }: { history: PortfolioHistory }) {
  const { series, ink } = useChartTheme();
  const accounts = history.accounts.filter((a) => a.points.length > 0);
  const option = {
    animation: false,
    textStyle: { fontFamily: 'Segoe UI, system-ui, sans-serif' },
    grid: { left: 8, right: 24, top: 16, bottom: 40, containLabel: true },
    legend: { bottom: 0, textStyle: { color: ink.secondary }, icon: 'roundRect', itemWidth: 12, itemHeight: 12 },
    tooltip: {
      trigger: 'axis',
      formatter: (items: { seriesName: string; value: [number, number] }[]) =>
        `${new Date(items[0].value[0]).toLocaleDateString('pl-PL')}<br/>` +
        items.map((item) => `${item.seriesName}: ${money(item.value[1])}`).join('<br/>'),
    },
    xAxis: {
      type: 'time',
      axisLine: { lineStyle: { color: ink.axis } },
      axisLabel: { color: ink.secondary },
      splitLine: { show: false },
    },
    yAxis: {
      type: 'value',
      scale: true,
      axisLabel: { color: ink.secondary },
      splitLine: { lineStyle: { color: ink.grid } },
    },
    series: accounts.map((account, index) => ({
      name: account.name,
      type: 'line',
      symbol: 'circle',
      symbolSize: 9,
      lineStyle: { width: 2, color: series[index % SERIES_COUNT] },
      itemStyle: { color: series[index % SERIES_COUNT], borderColor: ink.surface, borderWidth: 2 },
      data: account.points.map((p) => [new Date(p.asOf).getTime(), Number(p.netWorth)]),
    })),
  };
  return (
    <ChartCard
      title="Historia wycen"
      help="valuationDate"
      subtitle="Każdy punkt to wycena z zaimportowanego raportu. Nic nie jest dopisywane wstecz, więc linia rośnie wraz z kolejnymi importami."
      table={{
        headers: ['Konto / stan na', 'Wartość'],
        rows: accounts.flatMap((account) =>
          account.points.map((p) => [`${account.name}, ${fmtDate(p.asOf)}`, fmtMoney(p.netWorth)]),
        ),
      }}
    >
      <Chart option={option} height={260} label="Historia wycen kont z importów" />
    </ChartCard>
  );
}

type SeriesKey = 'capital' | 'invested' | 'value' | 'gain';

const SERIES_HELP: Record<SeriesKey, TermKey> = { capital: 'capital', invested: 'invested', value: 'netWorth', gain: 'growth' };

const SERIES_LABELS: Record<SeriesKey, string> = {
  capital: 'Wpłacony kapitał',
  invested: 'Zainwestowane netto',
  value: 'Wartość majątku',
  gain: 'Przyrost (zysk brutto)',
};

// Fixed colour slot per series (colour follows the entity, whichever series are switched on).
const SERIES_SLOT: Record<SeriesKey, number> = { capital: 0, invested: 1, value: 2, gain: 3 };

const PRESETS: { label: string; show: Record<SeriesKey, boolean> }[] = [
  { label: 'Tylko wpłaty', show: { capital: true, invested: false, value: false, gain: false } },
  { label: 'Tylko przyrosty', show: { capital: false, invested: false, value: false, gain: true } },
  { label: 'Razem', show: { capital: true, invested: false, value: true, gain: true } },
];

function Growth({ data }: { data: DashboardData }) {
  const { series, ink } = useChartTheme();
  const [scope, setScope] = useState<'all' | number>('all');
  const [show, setShow] = useState<Record<SeriesKey, boolean>>(PRESETS[2].show);

  const growth = useMemo(() => buildGrowth(scope, data.capital, data.history), [scope, data.capital, data.history]);
  const keys = (Object.keys(SERIES_LABELS) as SeriesKey[]).filter((key) => show[key]);
  const activePreset = PRESETS.find((preset) => keys.every((k) => preset.show[k]) && keys.length === Object.values(preset.show).filter(Boolean).length);

  const option = {
    animation: false,
    textStyle: { fontFamily: 'Segoe UI, system-ui, sans-serif' },
    grid: { left: 8, right: 24, top: 16, bottom: 40, containLabel: true },
    legend: { bottom: 0, textStyle: { color: ink.secondary }, icon: 'roundRect', itemWidth: 12, itemHeight: 12 },
    tooltip: { trigger: 'axis', valueFormatter: (v: number) => money(v) },
    xAxis: {
      type: 'time',
      axisLine: { lineStyle: { color: ink.axis } },
      axisLabel: { color: ink.secondary },
      splitLine: { show: false },
    },
    yAxis: {
      type: 'value',
      scale: true,
      axisLabel: { color: ink.secondary },
      splitLine: { lineStyle: { color: ink.grid } },
    },
    series: keys.map((key) => {
      const color = series[SERIES_SLOT[key]];
      const isStep = key === 'capital' || key === 'invested';
      return {
        name: SERIES_LABELS[key],
        type: 'line',
        step: isStep ? 'end' : false,
        symbol: isStep ? 'none' : 'circle',
        symbolSize: 9,
        lineStyle: { width: 2, color },
        itemStyle: { color, borderColor: ink.surface, borderWidth: 2 },
        data: growth[key],
      };
    }),
  };

  // Table: the same selection as the chart. With values or gains it lists the dates of real valuations;
  // with only flows it lists every day on which the capital changed.
  const at = (points: TimePoint[], t: number) => {
    let found: number | undefined;
    for (const [pt, v] of points) {
      if (pt <= t) {
        found = v;
      }
    }
    return found;
  };
  const hasPoint = (points: TimePoint[], t: number) => points.some(([pt]) => pt === t);
  const valuationDates = show.value || show.gain;
  const tableDates = valuationDates ? growth.value.map(([t]) => t) : growth.capital.map(([t]) => t);
  const cell = (key: SeriesKey, t: number) => {
    const points = growth[key];
    const exact = key === 'value' || key === 'gain';
    return exact && !hasPoint(points, t) ? '—' : money(at(points, t) ?? 0);
  };
  const rows = tableDates.map((t) => [new Date(t).toLocaleDateString('pl-PL'), ...keys.map((key) => cell(key, t))]);
  const noValues = (show.value || show.gain) && growth.value.length === 0;
  const controls = (
    <>
      <div className="chart-control-row">
        <label className="inline">
          Konto
          <select value={String(scope)} onChange={(e) => setScope(e.target.value === 'all' ? 'all' : Number(e.target.value))}>
            <option value="all">Wszystkie konta</option>
            {data.capital.accounts.map((account) => (
              <option key={account.accountId} value={account.accountId}>
                {account.name}
              </option>
            ))}
          </select>
        </label>
        <div className="seg" role="group" aria-label="Gotowe zestawy">
          {PRESETS.map((preset) => (
            <button
              key={preset.label}
              className={preset === activePreset ? 'seg-item active' : 'seg-item'}
              aria-pressed={preset === activePreset}
              onClick={() => setShow(preset.show)}
            >
              {preset.label}
            </button>
          ))}
        </div>
      </div>
      <div className="chart-control-row">
        {(Object.keys(SERIES_LABELS) as SeriesKey[]).map((key) => (
          <label key={key} className="inline check">
            <input type="checkbox" checked={show[key]} onChange={(e) => setShow({ ...show, [key]: e.target.checked })} />
            <span className="swatch" style={{ background: series[SERIES_SLOT[key]] }} />
            {SERIES_LABELS[key]}<Help term={SERIES_HELP[key]} />
          </label>
        ))}
      </div>
    </>
  );

  return (
    <ChartCard
      title="Wzrost majątku a wpłaty"
      subtitle="Wpłaty i zainwestowane kwoty znamy dzień po dniu z operacji gotówkowych. Wartość i przyrost znamy tylko z dat zaimportowanych raportów, bo raporty nie zawierają cen z pozostałych dni, więc nic nie jest między nimi dorysowywane."
      controls={controls}
      table={{ headers: ['Stan na', ...keys.map((key) => SERIES_LABELS[key])], rows }}
    >
      {keys.length === 0 ? (
        <p className="muted">Zaznacz co najmniej jedną serię.</p>
      ) : (
        <>
          <Chart option={option} height={300} label="Wzrost majątku na tle wpłat" />
          {noValues && <p className="warn small">Brak zaimportowanych wycen dla wybranych kont.</p>}
          {growth.skippedDays > 0 && scope === 'all' && (
            <p className="muted small">
              Łączną wartość pokazuję tylko dla dni, w których zaimportowano raporty wszystkich kont. Pominięte dni:{' '}
              {growth.skippedDays}. Wybierz konkretne konto, żeby zobaczyć je osobno.
            </p>
          )}
        </>
      )}
    </ChartCard>
  );
}

function TopHoldings({ portfolio }: { portfolio: Portfolio }) {
  const holdings = mergedHoldings(portfolio).slice(0, 5);
  const positions = Number(portfolio.totals.positionsValue);
  return (
    <section className="card">
      <header className="card-head">
        <h2>Największe pozycje</h2>
      </header>
      {holdings.length === 0 ? (
        <p className="muted">Brak otwartych pozycji.</p>
      ) : (
        <table>
          <thead>
            <tr>
              <th>Instrument</th>
              <th className="num">Wartość</th>
              <th className="num">Udział w pozycjach</th>
              <th className="num">Zysk</th>
            </tr>
          </thead>
          <tbody>
            {holdings.map((h) => (
              <tr key={h.instrumentId}>
                <td>
                  <strong>{h.ticker}</strong>
                  <div className="muted small">{h.name}</div>
                </td>
                <td className="num">{fmtMoney(h.value)}</td>
                <td className="num">{fmtPercent(String(Number(h.value) / positions))}</td>
                <td className={`num ${signClass(h.netProfit)}`}>{fmtMoney(h.netProfit)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  );
}

function Freshness({ data }: { data: DashboardData }) {
  const now = Date.now();
  const last = data.imports.find((entry) => entry.status === 'COMPLETED');
  return (
    <section className="card">
      <header className="card-head">
        <h2>Aktualność danych</h2>
      </header>
      <table>
        <thead>
          <tr>
            <th>Konto</th>
            <th className="num">Wycena z dnia<Help term="valuationDate" /></th>
            <th className="num">Wiek</th>
          </tr>
        </thead>
        <tbody>
          {data.portfolio.accounts.map((account) => {
            const days = account.asOf ? Math.floor((now - new Date(account.asOf).getTime()) / DAY_MS) : null;
            const stale = days != null && days > STALE_AFTER_DAYS;
            return (
              <tr key={account.id}>
                <td>{account.name}</td>
                <td className="num">{fmtDate(account.asOf)}</td>
                <td className={`num ${stale ? 'warn' : ''}`}>{days == null ? '—' : `${days} dni`}</td>
              </tr>
            );
          })}
        </tbody>
      </table>
      <p className="muted small">
        Aplikacja nie pobiera kursów z internetu. Wartości są takie, jak w ostatnio zaimportowanych raportach
        {last ? ` (ostatni import: ${fmtDate(last.importedAt)})` : ''}. Starsze niż {STALE_AFTER_DAYS} dni oznaczam
        ostrzeżeniem, bo od tamtej pory ceny mogły się zmienić.
      </p>
    </section>
  );
}

export const WIDGETS: Record<WidgetId, WidgetDef> = {
  netWorth: {
    title: 'Wartość majątku',
    description: 'Pozycje plus gotówka.',
    wide: false,
    render: ({ portfolio }) => <Tile help="netWorth" label="Wartość majątku" value={fmtMoney(portfolio.totals.netWorth)} />,
  },
  capital: {
    title: 'Wpłacony kapitał',
    description: 'Wpłaty minus wypłaty z zewnątrz.',
    wide: false,
    render: ({ portfolio }) => <Tile help="capital" label="Wpłacony kapitał" value={fmtMoney(portfolio.totals.capital)} />,
  },
  profit: {
    title: 'Zysk brutto',
    description: 'Wartość minus kapitał, przed podatkiem.',
    wide: false,
    render: ({ portfolio }) => (
      <Tile
        help="profit"
        label="Zysk brutto (przed podatkiem)"
        value={fmtMoney(portfolio.totals.profit)}
        sub={fmtPercent(portfolio.totals.profitRatio)}
        tone={signClass(portfolio.totals.profit)}
      />
    ),
  },
  cash: {
    title: 'Gotówka',
    description: 'Niezainwestowane środki i ich udział w majątku.',
    wide: false,
    render: ({ portfolio }) => {
      const { cash, netWorth } = portfolio.totals;
      return (
        <Tile
          label="Gotówka (niezainwestowana)"
          value={fmtMoney(cash)}
          sub={isZero(netWorth) ? undefined : `${fmtPercent(String(Number(cash) / Number(netWorth)))} majątku`}
        />
      );
    },
  },
  positions: {
    title: 'Pozycje',
    description: 'Wartość otwartych pozycji.',
    wide: false,
    render: ({ portfolio }) => <Tile label="Pozycje" value={fmtMoney(portfolio.totals.positionsValue)} />,
  },
  allocation: {
    title: 'Struktura majątku',
    description: 'Wykres udziału pozycji i gotówki.',
    wide: true,
    render: ({ portfolio }) => <Allocation portfolio={portfolio} />,
  },
  accounts: {
    title: 'Wartość według kont',
    description: 'Porównanie kont.',
    wide: true,
    render: ({ portfolio }) => <Accounts portfolio={portfolio} />,
  },
  growth: {
    title: 'Wzrost majątku a wpłaty',
    description: 'Wpłaty, zainwestowane kwoty, wartość i przyrost na jednym wykresie, z wyborem serii.',
    wide: true,
    render: (data) => <Growth data={data} />,
  },
  history: {
    title: 'Historia wycen',
    description: 'Wyceny z kolejnych importów.',
    wide: true,
    render: ({ history }) => <History history={history} />,
  },
  topHoldings: {
    title: 'Największe pozycje',
    description: 'Pięć największych instrumentów.',
    wide: true,
    render: ({ portfolio }) => <TopHoldings portfolio={portfolio} />,
  },
  freshness: {
    title: 'Aktualność danych',
    description: 'Z jakiego dnia są wyceny i ostrzeżenie o starych danych.',
    wide: true,
    render: (data) => <Freshness data={data} />,
  },
};