import Notice from '../components/Notice';
import { useCallback, useEffect, useState } from 'react';
import {
  fetchCapitalHistory,
  fetchHistory,
  fetchPortfolio,
  fetchSetting,
  fetchValuationHistory,
  saveSetting,
} from '../api';
import {
  defaultLayout,
  moveInGroup,
  parseLayout,
  serializeLayout,
  SETTING_KEY,
  type LayoutItem,
  type WidgetId,
} from '../dashboard/layout';
import Arrangeable from '../arrange/Arrangeable';
import { WIDGETS, type DashboardData } from '../dashboard/widgets';

type Props = { onNavigate: (page: string) => void };

/** Real data only. Which widgets show, and in what order, is the user's choice and is stored locally. */
export default function DashboardPage({ onNavigate }: Props) {
  const [data, setData] = useState<DashboardData | null>(null);
  const [layout, setLayout] = useState<LayoutItem[]>(defaultLayout);
  const [editing, setEditing] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    Promise.all([fetchPortfolio(), fetchValuationHistory(), fetchCapitalHistory(), fetchHistory(), fetchSetting(SETTING_KEY)])
      .then(([portfolio, history, capital, imports, stored]) => {
        setData({ portfolio, history, capital, imports });
        setLayout(parseLayout(stored));
      })
      .catch((e: Error) => setError(e.message));
  }, []);

  const change = useCallback((next: LayoutItem[]) => {
    setLayout(next);
    saveSetting(SETTING_KEY, serializeLayout(next)).catch((e: Error) =>
      setError(`Nie udało się zapisać układu: ${e.message}`),
    );
  }, []);

  if (!data) {
    return error ? <p className="fail">{error}</p> : <p className="muted">Wczytywanie…</p>;
  }
  if (data.portfolio.accounts.length === 0) {
    return (
      <div className="card empty">
        <h2>Brak danych</h2>
        <p className="muted">
          Dashboard pokazuje Twój prawdziwy portfel, więc najpierw zaimportuj raport z XTB (.xlsx albo .zip).
        </p>
        <button className="btn primary" onClick={() => onNavigate('import')}>
          Przejdź do importu
        </button>
      </div>
    );
  }

  const items = editing ? layout : layout.filter((item) => item.visible);
  // Summary figures and charts/tables are two independent groups, so hiding one figure never pulls a chart
  // up into the row of figures.
  const isTile = (id: WidgetId) => !WIDGETS[id].wide;
  const tiles = items.filter((item) => isTile(item.id));
  const panels = items.filter((item) => !isTile(item.id));
  // These two sit side by side; every other chart or table takes the whole row, and so does one left alone.
  const HALF: WidgetId[] = ['allocation', 'accounts'];
  const halvesShown = panels.filter((item) => HALF.includes(item.id) && item.visible).length;

  // Dragging reorders only what is shown in that group; hidden widgets keep their places in the saved layout.
  const reorderGroup = (group: LayoutItem[]) => (keys: string[]) => {
    const shown = new Set(group.map((item) => item.id));
    const queue = keys.map((key) => layout.find((item) => item.id === key)).filter((item): item is LayoutItem => item !== undefined);
    let next = 0;
    change(layout.map((item) => (shown.has(item.id) ? (queue[next++] ?? item) : item)));
  };

  const renderWidget = (item: LayoutItem, group: 'tile' | 'panel') => {
    const index = layout.findIndex((candidate) => candidate.id === item.id);
    const widget = WIDGETS[item.id];
    const sameGroup = (id: WidgetId) => (group === 'tile') === isTile(id);
    const groupIds = layout.filter((l) => sameGroup(l.id)).map((l) => l.id);
    const half = group === 'panel' && HALF.includes(item.id) && halvesShown >= 2;
    const className = ['widget', group === 'panel' ? (half ? 'half' : 'full') : '', editing && !item.visible ? 'dimmed' : '']
      .filter(Boolean)
      .join(' ');
    return (
      <div key={item.id} data-module={item.id} className={className}>
        {editing && (
          <div className="widget-tools">
            <label className="inline">
              <input
                type="checkbox"
                checked={item.visible}
                onChange={(e) => change(layout.map((l) => (l.id === item.id ? { ...l, visible: e.target.checked } : l)))}
              />
              {widget.title}
            </label>
            <span>
              <button
                className="btn small-btn ghost"
                aria-label={`Przesuń ${widget.title} wcześniej`}
                disabled={groupIds[0] === item.id}
                onClick={() => change(moveInGroup(layout, index, -1, sameGroup))}
              >
                ↑
              </button>
              <button
                className="btn small-btn ghost"
                aria-label={`Przesuń ${widget.title} później`}
                disabled={groupIds[groupIds.length - 1] === item.id}
                onClick={() => change(moveInGroup(layout, index, 1, sameGroup))}
              >
                ↓
              </button>
            </span>
          </div>
        )}
        {widget.render(data)}
      </div>
    );
  };

  return (
    <>
      <div className="dash-bar">
        <p className="muted small">
          Dane rzeczywiste z raportów. Zysk jest brutto, przed podatkiem. Prognozy znajdziesz w Symulatorze.
        </p>
        <div className="dash-actions">
          {editing && (
            <button className="btn small-btn ghost" onClick={() => change(defaultLayout())}>
              Przywróć domyślne
            </button>
          )}
          <button className={editing ? 'btn small-btn primary' : 'btn small-btn'} onClick={() => setEditing(!editing)}>
            {editing ? 'Gotowe' : 'Dostosuj'}
          </button>
        </div>
      </div>
      {error && <Notice kind="fail" where="Dashboard">{error}</Notice>}
      {editing && (
        <p className="muted small">
          Wybierz, co ma być widoczne, i ustaw kolejność strzałkami. Podsumowanie i wykresy to osobne grupy, więc przesuwasz je niezależnie. Zmiany zapisują się od razu.
        </p>
      )}

      {tiles.length > 0 && (
        <>
          <h2 className="dash-heading">Podsumowanie</h2>
          <Arrangeable pageId="dashboard-tiles" className="dash-tiles" onReorder={reorderGroup(tiles)}>
            {tiles.map((item) => renderWidget(item, 'tile'))}
          </Arrangeable>
        </>
      )}
      {panels.length > 0 && (
        <>
          <h2 className="dash-heading">Wykresy i tabele</h2>
          <Arrangeable pageId="dashboard-panels" className="dash-panels" onReorder={reorderGroup(panels)}>
            {panels.map((item) => renderWidget(item, 'panel'))}
          </Arrangeable>
        </>
      )}
    </>
  );
}