import { useState } from 'react';
import CashAllocation from '../scenarios/CashAllocation';
import HistoricalTest from '../scenarios/HistoricalTest';
import SavedScenarios from '../scenarios/SavedScenarios';

type Props = { onNavigate: (page: string) => void };

const TABS = [
  { id: 'saved', label: 'Zapisane scenariusze' },
  { id: 'cash', label: 'Wolne środki: co zrobić z gotówką' },
  { id: 'history', label: 'Test na danych historycznych' },
] as const;

export default function ScenariosPage({ onNavigate }: Props) {
  const [tab, setTab] = useState<(typeof TABS)[number]['id']>('saved');
  return (
    <>
      <div className="seg" role="group" aria-label="Rodzaj scenariuszy">
        {TABS.map((item) => (
          <button key={item.id} className={item.id === tab ? 'seg-item active' : 'seg-item'} aria-pressed={item.id === tab} onClick={() => setTab(item.id)}>
            {item.label}
          </button>
        ))}
      </div>
      {tab === 'saved' && <SavedScenarios onNavigate={onNavigate} />}
      {tab === 'cash' && <CashAllocation />}
      {tab === 'history' && <HistoricalTest onNavigate={onNavigate} />}
    </>
  );
}