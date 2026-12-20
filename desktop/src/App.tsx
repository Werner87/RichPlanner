import { useEffect, useState } from 'react';
import { fetchHealth, type Health } from './api';
import Arrangeable from './arrange/Arrangeable';
import Mascot from './components/Mascot';
import DashboardPage from './pages/DashboardPage';
import BackupPage from './pages/BackupPage';
import ImportPage from './pages/ImportPage';
import PortfolioPage from './pages/PortfolioPage';
import ScenariosPage from './pages/ScenariosPage';
import UpdatePage from './pages/UpdatePage';
import SimulatorPage from './pages/SimulatorPage';
import FiPage from './pages/FiPage';
import PlanPage from './pages/PlanPage';
import BudgetPage from './pages/BudgetPage';
import { ThemeContext, type Theme } from './theme';

const NAV = [
  { id: 'dashboard', label: 'Dashboard' },
  { id: 'portfolio', label: 'Portfolio' },
  { id: 'import', label: 'Import' },
  { id: 'budget', label: 'Budżet' },
  { id: 'simulator', label: 'Symulator' },
  { id: 'fi', label: 'Niezależność' },
  { id: 'plan', label: 'Plan i rzeczywistość' },
  { id: 'scenarios', label: 'Scenariusze' },
  { id: 'backup', label: 'Kopia zapasowa' },
  { id: 'update', label: 'Aktualizacje' },
];

const iconProps = {
  width: 16,
  height: 16,
  viewBox: '0 0 24 24',
  fill: 'none',
  stroke: 'currentColor',
  strokeWidth: 2,
  strokeLinecap: 'round' as const,
  strokeLinejoin: 'round' as const,
  'aria-hidden': true,
};

function SunIcon() {
  return (
    <svg {...iconProps}>
      <circle cx="12" cy="12" r="4" />
      <path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M4.93 19.07l1.41-1.41M17.66 6.34l1.41-1.41" />
    </svg>
  );
}

function MoonIcon() {
  return (
    <svg {...iconProps}>
      <path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z" />
    </svg>
  );
}
function initialTheme(): Theme {
  return localStorage.getItem('theme') === 'light' ? 'light' : 'dark';
}

export default function App() {
  const [theme, setTheme] = useState<Theme>(initialTheme);
  const [active, setActive] = useState('dashboard');
  const [health, setHealth] = useState<Health | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    document.documentElement.dataset.theme = theme;
    localStorage.setItem('theme', theme);
  }, [theme]);

  useEffect(() => {
    fetchHealth()
      .then(setHealth)
      .catch((e: Error) => setError(e.message));
  }, []);

  return (
    <ThemeContext.Provider value={theme}>
    <div className="shell">
      <aside className="sidebar">
        <div className="brand">
          <Mascot size={62} />
          <span>RichPlanner</span>
        </div>
        <nav>
          {NAV.map((item) => (
            <button
              key={item.id}
              className={item.id === active ? 'nav-item active' : 'nav-item'}
              onClick={() => setActive(item.id)}
            >
              {item.label}
            </button>
          ))}
        </nav>
        <div className="theme-switch">
          <span className="theme-label">Motyw</span>
          <div className="seg" role="group" aria-label="Motyw">
            <button
              className={theme === 'light' ? 'seg-item active icon-btn' : 'seg-item icon-btn'}
              aria-pressed={theme === 'light'}
              aria-label="Motyw jasny"
              title="Motyw jasny"
              onClick={() => setTheme('light')}
            >
              <SunIcon />
            </button>
            <button
              className={theme === 'dark' ? 'seg-item active icon-btn' : 'seg-item icon-btn'}
              aria-pressed={theme === 'dark'}
              aria-label="Motyw ciemny"
              title="Motyw ciemny"
              onClick={() => setTheme('dark')}
            >
              <MoonIcon />
            </button>
          </div>
        </div>
      </aside>
      <main className="content">
        <h1>{NAV.find((n) => n.id === active)?.label}</h1>
        {active === 'dashboard' ? (
          <div key="dashboard" className="page-enter">
            <DashboardPage onNavigate={setActive} />
          </div>
        ) : (
          <Arrangeable key={active} pageId={active} className="arrange page-enter">
            {active === 'portfolio' && <PortfolioPage onNavigate={setActive} />}
            {active === 'import' && <ImportPage />}
            {active === 'budget' && <BudgetPage />}
            {active === 'simulator' && <SimulatorPage onNavigate={setActive} />}
            {active === 'fi' && <FiPage onNavigate={setActive} />}
            {active === 'plan' && <PlanPage onNavigate={setActive} />}
            {active === 'scenarios' && <ScenariosPage onNavigate={setActive} />}
            {active === 'backup' && <BackupPage />}
            {active === 'update' && <UpdatePage />}
          </Arrangeable>
        )}        <div className="status">
          {health && (
            <span className="ok">
              Backend działa (v{health.version}, Java {health.javaVersion}, baza v{health.schemaVersion})
            </span>
          )}
          {error && <span className="fail">Brak połączenia z backendem: {error}</span>}
          {!health && !error && <span className="muted">Łączenie z backendem…</span>}
        </div>
      </main>
    </div>
    </ThemeContext.Provider>
  );
}
