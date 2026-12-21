import Notice from '../components/Notice';
import { useEffect, useMemo, useState } from 'react';
import {
  copyScenario,
  deleteScenario,
  fetchScenarios,
  runScenario,
  saveSetting,
  updateScenario,
  type ScenarioView,
  type SimulationResponse,
  type ValueBasis,
} from '../api';
import { useChartTheme } from '../charts/chartTheme';
import Chart from '../charts/Chart';
import ChartCard from '../components/ChartCard';
import Help from '../help/Help';
import { fmtDate, fmtDateTime, fmtMoney } from '../format';
import { BASIS_FIELD, BASIS_LABELS, SETTING_KEY } from '../simulator/form';

type Props = { onNavigate: (page: string) => void };
type Compared = { scenario: ScenarioView; response: SimulationResponse };

const money = (value: number) => fmtMoney(String(value));

/** Saved assumptions. A scenario never holds real data or results, so it can be changed and copied freely. */
export default function SavedScenarios({ onNavigate }: Props) {
  const [items, setItems] = useState<ScenarioView[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [selected, setSelected] = useState<number[]>([]);
  const [renaming, setRenaming] = useState<{ id: number; name: string; description: string } | null>(null);
  const [compared, setCompared] = useState<Compared[] | null>(null);
  const [basis, setBasis] = useState<ValueBasis>('NET_REAL');
  const [busy, setBusy] = useState(false);

  const load = () =>
    fetchScenarios()
      .then(setItems)
      .catch((e: Error) => setError(e.message));

  useEffect(() => {
    void load();
  }, []);

  const guard = async (work: () => Promise<unknown>) => {
    setError(null);
    try {
      await work();
      await load();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    }
  };

  if (!items) {
    return error ? <p className="fail">{error}</p> : <p className="muted">Wczytywanie…</p>;
  }

  const open = (scenario: ScenarioView) =>
    guard(async () => {
      await saveSetting(SETTING_KEY, JSON.stringify(scenario.form));
      onNavigate('simulator');
    });

  const compare = async () => {
    setError(null);
    setBusy(true);
    try {
      const chosen = items.filter((s) => selected.includes(s.id));
      const responses = await Promise.all(chosen.map((s) => runScenario(s.id)));
      setCompared(chosen.map((scenario, i) => ({ scenario, response: responses[i] })));
    } catch (e) {
      setCompared(null);
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <p className="muted small">
        Scenariusz zapisuje założenia z Symulatora (ekran „Symulator”, przycisk „Zapisz jako scenariusz”). Nie zapisuje wyników:
        przy każdym otwarciu liczy je od nowa, a scenariusze zaczynające od portfela korzystają z jego aktualnego stanu.
      </p>
      {error && <Notice kind="fail" where="Zapisane scenariusze">{error}</Notice>}
      {items.length === 0 ? (
        <div className="card empty">
          <h2>Brak scenariuszy</h2>
          <p className="muted">Ustaw założenia w Symulatorze i zapisz je jako scenariusz, żeby je później porównać.</p>
          <button className="btn primary" onClick={() => onNavigate('simulator')}>
            Przejdź do Symulatora
          </button>
        </div>
      ) : (
        <section className="card">
          <table>
            <thead>
              <tr>
                <th />
                <th>Scenariusz</th>
                <th>Start</th>
                <th>Zapisano</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {items.map((scenario) => (
                <tr key={scenario.id}>
                  <td>
                    <input
                      type="checkbox"
                      aria-label={`Porównaj: ${scenario.name}`}
                      checked={selected.includes(scenario.id)}
                      onChange={(e) =>
                        setSelected(e.target.checked ? [...selected, scenario.id] : selected.filter((id) => id !== scenario.id))
                      }
                    />
                  </td>
                  <td>
                    {renaming?.id === scenario.id ? (
                      <div className="stack">
                        <input value={renaming.name} onChange={(e) => setRenaming({ ...renaming, name: e.target.value })} aria-label="Nazwa" />
                        <input value={renaming.description} onChange={(e) => setRenaming({ ...renaming, description: e.target.value })} aria-label="Opis" placeholder="Opis (opcjonalnie)" />
                        <div className="sim-row">
                          <button
                            className="btn primary small-btn"
                            onClick={() =>
                              guard(async () => {
                                await updateScenario(scenario.id, { name: renaming.name, description: renaming.description, request: null, form: null });
                                setRenaming(null);
                              })
                            }
                          >
                            Zapisz
                          </button>
                          <button className="btn ghost small-btn" onClick={() => setRenaming(null)}>
                            Anuluj
                          </button>
                        </div>
                      </div>
                    ) : (
                      <>
                        <strong>{scenario.name}</strong>
                        {scenario.description && <div className="muted small">{scenario.description}</div>}
                      </>
                    )}
                  </td>
                  <td>
                    {scenario.startMode === 'PORTFOLIO' ? 'Z portfela' : 'Wpisany kapitał'}
                    <div className="muted small">{fmtDate(scenario.startDate)}</div>
                  </td>
                  <td>{fmtDateTime(scenario.createdAt)}</td>
                  <td className="num">
                    <div className="row-actions">
                      <button className="btn small-btn" disabled={scenario.form == null} onClick={() => open(scenario)}>
                        Otwórz w Symulatorze
                      </button>
                      <button
                        className="btn ghost small-btn"
                        onClick={() => setRenaming({ id: scenario.id, name: scenario.name, description: scenario.description })}
                      >
                        Zmień nazwę
                      </button>
                      <button className="btn ghost small-btn" onClick={() => guard(() => copyScenario(scenario.id, `${scenario.name} (kopia)`))}>
                        Kopiuj
                      </button>
                      <button
                        className="btn remove small-btn"
                        onClick={() => {
                          if (window.confirm(`Usunąć scenariusz „${scenario.name}”? Tej operacji nie można cofnąć. Dane portfela nie zostaną zmienione.`)) {
                            setSelected(selected.filter((id) => id !== scenario.id));
                            setCompared(null);
                            void guard(() => deleteScenario(scenario.id));
                          }
                        }}
                      >
                        Usuń
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          <div className="actions">
            <button className="btn primary" disabled={selected.length < 2 || busy} onClick={compare}>
              {busy ? 'Liczę…' : `Porównaj zaznaczone (${selected.length})`}
            </button>
          </div>
        </section>
      )}
      {compared && <Comparison compared={compared} all={items} basis={basis} onBasis={setBasis} />}
    </>
  );
}

function Comparison({ compared, all, basis, onBasis }: { compared: Compared[]; all: ScenarioView[]; basis: ValueBasis; onBasis: (b: ValueBasis) => void }) {
  const { series, ink } = useChartTheme();
  const field = BASIS_FIELD[basis];
  const baseOf = (response: SimulationResponse) => response.scenarios.find((s) => s.name === 'BASE') ?? response.scenarios[0];

  const option = useMemo(
    () => ({
      animation: false,
      textStyle: { fontFamily: 'Segoe UI, system-ui, sans-serif' },
      grid: { left: 8, right: 24, top: 16, bottom: 40, containLabel: true },
      legend: { bottom: 0, textStyle: { color: ink.secondary }, icon: 'roundRect', itemWidth: 12, itemHeight: 12 },
      tooltip: { trigger: 'axis', valueFormatter: (v: number) => money(v) },
      xAxis: { type: 'time', axisLine: { lineStyle: { color: ink.axis } }, axisLabel: { color: ink.secondary }, splitLine: { show: false } },
      yAxis: { type: 'value', axisLabel: { color: ink.secondary }, splitLine: { lineStyle: { color: ink.grid } } },
      series: compared.map(({ scenario, response }) => {
        // Colour follows the scenario, not its place in the comparison.
        const color = series[all.findIndex((s) => s.id === scenario.id) % series.length];
        return {
          name: scenario.name,
          type: 'line',
          symbol: 'none',
          lineStyle: { width: 2, type: 'dashed', color },
          itemStyle: { color },
          data: baseOf(response).points.map((p) => [Date.parse(p.date), Number(p[field])]),
        };
      }),
    }),
    [compared, all, field, series, ink],
  );

  // The table lists values at the end of each scenario's own horizon, so differing horizons stay visible.
  const rows = compared.map(({ scenario, response }) => {
    const points = baseOf(response).points;
    const end = points[points.length - 1];
    return [
      scenario.name,
      `${Math.round((points.length - 1) / 12 * 10) / 10} l.`,
      fmtMoney(end.totalInvested),
      fmtMoney(end.nominalValue),
      fmtMoney(end.netValue),
      fmtMoney(end.netRealValue),
    ];
  });
  const sameHorizon = new Set(compared.map((c) => baseOf(c.response).points.length)).size === 1;
  const sameStart = new Set(compared.map((c) => c.response.start.startDate)).size === 1;

  return (
    <>
      <div className="forecast-banner"><Help term="forecast">PROGNOZA</Help>: porównanie wyników symulacji z założeń, nie dane rzeczywiste.</div>
      {!sameHorizon && <p className="warn small">Scenariusze mają różne horyzonty, więc ich linie kończą się w różnym czasie.</p>}
      {!sameStart && <p className="muted small">Scenariusze startują z różnych dat, więc wykres porównuje je na osi kalendarzowej.</p>}
      <ChartCard
        title="Porównanie scenariuszy"
        subtitle="Scenariusz bazowy każdego z wybranych. Linie przerywane to prognoza."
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
        table={{ headers: ['Scenariusz', 'Horyzont', 'Wpłacone', 'Brutto', 'Po podatku', 'Realnie po podatku'], rows }}
      >
        <Chart option={option} height={320} anchor="start" label="Porównanie scenariuszy" />
      </ChartCard>
    </>
  );
}