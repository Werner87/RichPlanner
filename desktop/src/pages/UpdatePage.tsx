import { useEffect, useState } from 'react';
import Notice from '../components/Notice';

type Stage =
  | { name: 'idle' }
  | { name: 'checking' }
  | { name: 'current' }
  | { name: 'available'; version: string; releaseDate: string | null; notes: string; sizeBytes: number | null }
  | { name: 'downloading'; percent: number; version: string }
  | { name: 'downloaded'; version: string }
  | { name: 'installing' };

const WHERE = 'Aktualizacje';

function megabytes(bytes: number | null): string {
  return bytes ? `${(bytes / 1024 / 1024).toFixed(0)} MB` : 'rozmiar nieznany';
}

/**
 * Updates come from the project's GitHub releases. The program is offline by default: it goes online only
 * while a check or a download is running, after the user agreed to it, reaches only GitHub and sends nothing
 * from the application. A downloaded update installs by itself.
 */
export default function UpdatePage() {
  const [version, setVersion] = useState<string>('…');
  const [stage, setStage] = useState<Stage>({ name: 'idle' });
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    window.richplanner.getAppVersion().then(setVersion, () => setVersion('?'));
  }, []);

  useEffect(
    () =>
      window.richplanner.onUpdateProgress((percent) =>
        setStage((current) => (current.name === 'downloading' ? { ...current, percent } : current)),
      ),
    [],
  );

  async function check() {
    const agreed = window.confirm(
      'Sprawdzenie aktualizacji wymaga połączenia z internetem.\n\n' +
        'Włącz internet na komputerze, jeśli jest wyłączony. Aplikacja połączy się tylko z github.com, żeby odczytać ' +
        'informację o najnowszej wersji. Nie wyśle żadnych Twoich danych, a zaraz po sprawdzeniu przestanie korzystać z sieci.\n\n' +
        'Kontynuować?',
    );
    if (!agreed) {
      return;
    }
    setError(null);
    setStage({ name: 'checking' });
    const result = await window.richplanner.checkForUpdate();
    if (result.status === 'available') {
      setStage({
        name: 'available',
        version: result.version,
        releaseDate: result.releaseDate,
        notes: result.notes,
        sizeBytes: result.sizeBytes,
      });
    } else if (result.status === 'current') {
      setStage({ name: 'current' });
    } else {
      setStage({ name: 'idle' });
      setError(result.message);
    }
  }

  async function install(downloaded: Extract<Stage, { name: 'downloaded' }>) {
    setError(null);
    setStage({ name: 'installing' });
    const result = await window.richplanner.installUpdate();
    if (result.status !== 'installing') {
      // Nothing was installed (for example the safety copy failed), so the download is kept for another try.
      setStage(downloaded);
      setError('message' in result ? result.message : 'Nie udało się zainstalować aktualizacji.');
    }
  }

  async function downloadAndInstall(found: Extract<Stage, { name: 'available' }>) {
    const agreed = window.confirm(
      `Pobrać i zainstalować wersję ${found.version} (${megabytes(found.sizeBytes)})?\n\n` +
        'Pobieranie wymaga połączenia z internetem. Włącz je teraz, jeśli jest wyłączone. Aplikacja połączy się tylko z github.com.\n\n' +
        'Po pobraniu połączenie z siecią zostanie zamknięte, a aplikacja sama zapisze kopię awaryjną danych, zainstaluje ' +
        'aktualizację i uruchomi się ponownie. Portfel, scenariusze i ustawienia zostają.\n\nKontynuować?',
    );
    if (!agreed) {
      return;
    }
    setError(null);
    setStage({ name: 'downloading', percent: 0, version: found.version });
    const result = await window.richplanner.downloadUpdate();
    if (result.status !== 'downloaded') {
      setStage(found);
      setError('message' in result ? result.message : 'Nie udało się pobrać aktualizacji.');
      return;
    }
    await install({ name: 'downloaded', version: found.version });
  }

  const online = stage.name === 'checking' || stage.name === 'downloading';

  return (
    <>
      <div className="card">
        <h2>Aktualizacje</h2>
        <p>
          Zainstalowana wersja: <strong>{version}</strong>
        </p>
        <p className="small">
          Połączenie z internetem:{' '}
          <strong className={online ? 'warn' : 'ok'}>
            {stage.name === 'checking' ? 'otwarte (trwa sprawdzanie)' : stage.name === 'downloading' ? 'otwarte (trwa pobieranie)' : 'zamknięte'}
          </strong>
        </p>
        <p className="muted">
          Nowe wersje są publikowane na GitHubie. Aplikacja na co dzień działa offline i nie sprawdza aktualizacji sama.
          Przed każdym sprawdzeniem i pobraniem zapyta o zgodę na połączenie, a po zakończeniu je zamknie. Nie wysyła
          przy tym żadnych Twoich danych.
        </p>
        <p className="muted">
          Pobrana aktualizacja instaluje się sama: aplikacja zapisuje kopię awaryjną danych w folderze „backups-auto”,
          zamyka się i uruchamia ponownie. Portfel, scenariusze i ustawienia zostają. Wersji nie da się cofnąć do starszej.
        </p>

        {(stage.name === 'idle' || stage.name === 'current' || stage.name === 'checking') && (
          <div className="clear-actions">
            <button className="btn primary" onClick={check} disabled={stage.name === 'checking'}>
              {stage.name === 'checking' ? 'Sprawdzanie…' : 'Sprawdź aktualizacje'}
            </button>
            <span className="net-tag">wymaga internetu</span>
          </div>
        )}
        {stage.name === 'current' && <p className="ok">Masz najnowszą wersję. Połączenie z internetem zostało zamknięte.</p>}

        {stage.name === 'available' && (
          <div className="clear-confirm">
            <p>
              <strong>Dostępna wersja {stage.version}</strong> ({megabytes(stage.sizeBytes)})
              {stage.releaseDate ? `, wydana ${new Date(stage.releaseDate).toLocaleDateString('pl-PL')}` : ''}.
              Połączenie z internetem zostało zamknięte.
            </p>
            {stage.notes && <p className="muted" style={{ whiteSpace: 'pre-wrap' }}>{stage.notes}</p>}
            <div className="clear-actions">
              <button className="btn primary" onClick={() => downloadAndInstall(stage)}>
                Pobierz i zainstaluj
              </button>
              <span className="net-tag">wymaga internetu</span>
            </div>
          </div>
        )}

        {stage.name === 'downloading' && (
          <div className="clear-confirm" role="status">
            <p>
              Pobieranie wersji {stage.version}: <strong>{stage.percent}%</strong>. Po pobraniu aplikacja sama się
              zaktualizuje i uruchomi ponownie.
            </p>
            <progress value={stage.percent} max={100} style={{ width: '100%' }} />
          </div>
        )}

        {stage.name === 'downloaded' && (
          <div className="clear-confirm">
            <p>
              <strong>Wersja {stage.version} jest pobrana</strong>, ale nie została jeszcze zainstalowana. Połączenie z
              internetem jest zamknięte.
            </p>
            <div className="clear-actions">
              <button className="btn primary" onClick={() => install(stage)}>
                Spróbuj zainstalować ponownie
              </button>
            </div>
          </div>
        )}

        {stage.name === 'installing' && (
          <p role="status">Zapisuję kopię awaryjną i instaluję. Aplikacja zaraz się zamknie i uruchomi ponownie…</p>
        )}

        {error && <Notice kind="fail" where={WHERE}>{error}</Notice>}
      </div>
    </>
  );
}
