import Notice from '../components/Notice';
import { useState } from 'react';
import { clearData, createBackup, inspectBackup, restoreBackup, type BackupInfo, type ClearResult, type ClearScope } from '../api';
import { fmtDateTime } from '../format';

function describe(info: BackupInfo): string {
  const size = (info.databaseBytes / 1024 / 1024).toFixed(2).replace('.', ',');
  return `kopia z ${fmtDateTime(info.createdAt)}, wersja aplikacji ${info.appVersion || '?'}, baza v${info.schemaVersion} (${size} MB), obrazów instrumentów: ${info.images}`;
}

const CLEAR_OPTIONS: { scope: ClearScope; title: string; text: string }[] = [
  {
    scope: 'PORTFOLIO',
    title: 'Portfel i importy',
    text: 'Konta, historia importów, operacje gotówkowe, pozycje, wyceny i kursy z raportów. Karty instrumentów, ceny historyczne i scenariusze zostają.',
  },
  {
    scope: 'MARKET',
    title: 'Dane historyczne',
    text: 'Pobrane lub wczytane notowania instrumentów i kursów walut oraz zapamiętane symbole. Portfel zostaje.',
  },
  {
    scope: 'SCENARIOS',
    title: 'Zapisane scenariusze',
    text: 'Scenariusze z ekranu Scenariusze. Ostatnie ustawienia formularzy zostają.',
  },
  {
    scope: 'EXPENSES',
    title: 'Wydatki codzienne',
    text: 'Zakupy zaimportowane z plików CSV (paragony, listy zakupów) razem z ich pozycjami. Przychody i wydatki wpisane w Budżecie ręcznie zostają.',
  },
  {
    scope: 'EVERYTHING',
    title: 'Wszystko',
    text: 'Całość powyżej oraz karty instrumentów (ISIN, notatki, obrazy) i wszystkie ustawienia, w tym układ Dashboardu. Aplikacja wraca do stanu po świeżej instalacji.',
  },
];

const CONFIRM_WORD = 'USUŃ';

function summarize(result: ClearResult): string {
  const rows = Object.values(result.removed).reduce((sum, n) => sum + n, 0);
  const copy = result.safetyCopy ? ` Kopia awaryjna: ${result.safetyCopy}.` : ' Kopii awaryjnej nie zapisano.';
  return `Wyczyszczono dane (usunięte wiersze: ${rows}).${copy}`;
}

/** Backup is one ZIP with the database and the pictures. Restoring swaps the data in when the backend restarts. */
export default function BackupPage() {
  const [busy, setBusy] = useState<'create' | 'restore' | 'clear' | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  const [scopes, setScopes] = useState<ClearScope[]>([]);
  const [keepCopy, setKeepCopy] = useState(true);
  const [confirming, setConfirming] = useState(false);
  const [typed, setTyped] = useState('');
  const [clearError, setClearError] = useState<string | null>(null);
  const [clearMessage, setClearMessage] = useState<string | null>(null);

  const everything = scopes.includes('EVERYTHING');
  // "Wszystko" already contains the rest, so it is selected on its own.
  const needsTyping = everything || !keepCopy;
  const confirmed = !needsTyping || typed.trim().toLocaleUpperCase('pl') === CONFIRM_WORD;

  function toggle(scope: ClearScope) {
    setConfirming(false);
    setTyped('');
    setClearMessage(null);
    setScopes((current) => {
      if (scope === 'EVERYTHING') {
        return current.includes('EVERYTHING') ? [] : ['EVERYTHING'];
      }
      const without = current.filter((s) => s !== 'EVERYTHING');
      return without.includes(scope) ? without.filter((s) => s !== scope) : [...without, scope];
    });
  }

  async function create() {
    setError(null);
    setMessage(null);
    const path = await window.richplanner.saveBackupPath();
    if (!path) {
      return;
    }
    setBusy('create');
    try {
      const info = await createBackup(path);
      setMessage(`Zapisano kopię zapasową: ${path} (${describe(info)}).`);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(null);
    }
  }

  async function restore() {
    setError(null);
    setMessage(null);
    const path = await window.richplanner.pickFile('backup');
    if (!path) {
      return;
    }
    setBusy('restore');
    try {
      const info = await inspectBackup(path);
      const confirmedRestore = window.confirm(
        `Przywrócić dane z tej kopii?\n\n${describe(info)}\n\n` +
          'Wszystkie obecne dane (portfel, importy, scenariusze, ustawienia) zostaną zastąpione danymi z kopii. ' +
          'Obecne dane są przed tym odkładane do folderu „backups-auto” w katalogu danych aplikacji, więc nie znikną bezpowrotnie. ' +
          'Aplikacja uruchomi się ponownie.',
      );
      if (!confirmedRestore) {
        return;
      }
      await restoreBackup(path);
      // The backend swaps the data in while it starts; the window reloads once it is up.
      await window.richplanner.restartBackend();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(null);
    }
  }

  async function clear() {
    setClearError(null);
    setClearMessage(null);
    setBusy('clear');
    try {
      const result = await clearData(scopes, keepCopy);
      setClearMessage(summarize(result));
      setScopes([]);
      setConfirming(false);
      setTyped('');
    } catch (e) {
      setClearError((e as Error).message);
    } finally {
      setBusy(null);
    }
  }

  const chosen = CLEAR_OPTIONS.filter((option) => scopes.includes(option.scope));

  return (
    <>
      <div className="card">
        <h2>Kopia zapasowa</h2>
        <p className="muted">
          Kopia to jeden plik .zip z całą bazą (konta, operacje, pozycje, scenariusze, ceny historyczne, ustawienia)
          i obrazami instrumentów. Nie zawiera Twoich oryginalnych raportów XTB, bo te masz osobno. Plik zapisujesz
          tam, gdzie chcesz, np. na dysku zewnętrznym albo w chmurze, aplikacja niczego sama nie wysyła.
        </p>
        <button className="btn primary" onClick={create} disabled={busy !== null}>
          {busy === 'create' ? 'Zapisywanie…' : 'Zapisz kopię zapasową…'}
        </button>
        {message && <p className="ok">{message}</p>}
      </div>

      <div className="card">
        <h2>Przywracanie z kopii</h2>
        <p className="muted">
          Wskaż plik kopii, zobaczysz jej opis i dopiero po potwierdzeniu dane zostaną zastąpione. Kopia jest wcześniej
          sprawdzana (format, spójność bazy, wersja). Pliku z nowszej wersji aplikacji nie da się odtworzyć.
        </p>
        <button className="btn" onClick={restore} disabled={busy !== null}>
          {busy === 'restore' ? 'Przywracanie…' : 'Przywróć z kopii…'}
        </button>
      </div>

      <div className="card danger-zone">
        <h2>Czyszczenie danych</h2>
        <p className="muted">
          Zaznacz, co usunąć z aplikacji. Nic nie jest zaznaczone domyślnie. Raporty XTB, które masz na dysku, nie są
          ruszane, więc portfel można zaimportować od nowa.
        </p>

        <div className="clear-options">
          {CLEAR_OPTIONS.map((option) => (
            <label key={option.scope} className={`clear-option${scopes.includes(option.scope) ? ' on' : ''}`}>
              <input
                type="checkbox"
                checked={scopes.includes(option.scope)}
                onChange={() => toggle(option.scope)}
                disabled={busy !== null}
              />
              <span>
                <strong>{option.title}</strong>
                <span className="muted">{option.text}</span>
              </span>
            </label>
          ))}
        </div>

        <label className="clear-keep">
          <input
            type="checkbox"
            checked={keepCopy}
            onChange={(e) => {
              setKeepCopy(e.target.checked);
              setConfirming(false);
              setTyped('');
            }}
            disabled={busy !== null}
          />
          <span>
            Zapisz kopię awaryjną przed czyszczeniem (zalecane). Trafia do folderu „backups-auto” w katalogu danych
            aplikacji i da się z niej przywrócić dane. Zostaje pięć ostatnich takich kopii.
          </span>
        </label>
        {!keepCopy && (
          <p className="clear-warning">
            Bez kopii awaryjnej czyszczenia nie da się cofnąć. Dane przepadną, chyba że masz własną kopię zapasową.
          </p>
        )}

        {!confirming && (
          <button className="btn danger" onClick={() => setConfirming(true)} disabled={busy !== null || scopes.length === 0}>
            Wyczyść zaznaczone…
          </button>
        )}

        {confirming && (
          <div className="clear-confirm" role="alertdialog" aria-label="Potwierdzenie czyszczenia danych">
            <p>
              <strong>Czy na pewno usunąć:</strong> {chosen.map((option) => option.title.toLocaleLowerCase('pl')).join(', ')}?
            </p>
            <p className="muted">
              {keepCopy
                ? 'Przed usunięciem zapiszę kopię awaryjną. Jeśli się nie uda, niczego nie usunę.'
                : 'Nie zapiszę kopii awaryjnej, więc tego nie da się cofnąć.'}
            </p>
            {needsTyping && (
              <label className="clear-type">
                <span>
                  Wpisz <strong>{CONFIRM_WORD}</strong>, żeby potwierdzić:
                </span>
                <input value={typed} onChange={(e) => setTyped(e.target.value)} autoFocus spellCheck={false} />
              </label>
            )}
            <div className="clear-actions">
              <button className="btn danger" onClick={clear} disabled={busy !== null || !confirmed}>
                {busy === 'clear' ? 'Czyszczenie…' : 'Tak, wyczyść'}
              </button>
              <button
                className="btn"
                onClick={() => {
                  setConfirming(false);
                  setTyped('');
                }}
                disabled={busy === 'clear'}
              >
                Anuluj
              </button>
            </div>
          </div>
        )}

        {clearMessage && <p className="ok">{clearMessage}</p>}
        {clearError && <Notice kind="fail" where="Czyszczenie danych">{clearError}</Notice>}
        <p className="muted clear-note">
          Pliki w folderze „backups-auto” (kopie awaryjne i dane sprzed przywrócenia) nadal zawierają dawne dane. Jeśli
          chcesz pozbyć się wszystkiego, usuń ten folder ręcznie. Kopię swojego portfela trzymaj osobno, jeśli chcesz
          mieć do niej dostęp.
        </p>
      </div>

      {error && <Notice kind="fail" where="Kopia zapasowa">{error}</Notice>}
    </>
  );
}
