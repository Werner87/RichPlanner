import { useState, type ReactNode } from 'react';
import Help from '../help/Help';
import type { TermKey } from '../help/glossary';

export type TableView = { headers: string[]; rows: string[][] };

type View = 'chart' | 'pie' | 'table';

type Props = {
  title: string;
  /** A term explained next to the title. */
  help?: TermKey;
  subtitle?: string;
  table: TableView;
  /** Controls that apply to every view of the data (scope, which series to show, ...). */
  controls?: ReactNode;
  /** A pie view, offered only where parts of a whole make sense. */
  pie?: ReactNode;
  children: ReactNode;
};

/** A chart with alternative views (pie where it fits, always a table), so numbers never depend on colour. */
export default function ChartCard({ title, help, subtitle, table, pie, controls, children }: Props) {
  const [view, setView] = useState<View>('chart');
  const views: { id: View; label: string }[] = [
    { id: 'chart', label: 'Wykres' },
    ...(pie ? [{ id: 'pie' as const, label: 'Kołowy' }] : []),
    { id: 'table', label: 'Tabela' },
  ];

  return (
    <section className="card chart-card">
      <header className="card-head">
        <h2>
          {title}
          {help && <Help term={help} />}
        </h2>
        <div className="seg" role="group" aria-label="Widok danych">
          {views.map((item) => (
            <button
              key={item.id}
              className={item.id === view ? 'seg-item active' : 'seg-item'}
              aria-pressed={item.id === view}
              onClick={() => setView(item.id)}
            >
              {item.label}
            </button>
          ))}
        </div>
      </header>
      {subtitle && <p className="muted small">{subtitle}</p>}
      {controls && <div className="chart-controls">{controls}</div>}
      {view === 'table' ? (
        <table>
          <thead>
            <tr>
              {table.headers.map((header, i) => (
                <th key={header} className={i > 0 ? 'num' : ''}>
                  {header}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {table.rows.map((row, r) => (
              <tr key={r}>
                {row.map((cell, i) => (
                  <td key={i} className={i > 0 ? 'num' : ''}>
                    {cell}
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      ) : view === 'pie' && pie ? (
        pie
      ) : (
        children
      )}
    </section>
  );
}