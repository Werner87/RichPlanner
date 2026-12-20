import Notice from '../components/Notice';
import CurrencySelect from '../components/CurrencySelect';
import { useCallback, useEffect, useState } from 'react';
import Help from '../help/Help';
import {
  commitImport,
  fetchHistory,
  previewReport,
  type HistoryEntry,
  type ImportResult,
  type Preview,
} from '../api';
import { fmtDate, fmtDateTime, fmtMoney } from '../format';

/** Two steps: preview shows exactly what would be stored, and only then does the user import it. */
export default function ImportPage() {
  const [previews, setPreviews] = useState<Preview[]>([]);
  const [history, setHistory] = useState<HistoryEntry[]>([]);
  const [results, setResults] = useState<{ fileName: string; result: ImportResult }[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const reloadHistory = useCallback(() => {
    fetchHistory()
      .then(setHistory)
      .catch((e: Error) => setError(e.message));
  }, []);

  useEffect(reloadHistory, [reloadHistory]);

  async function chooseFile() {
    setError(null);
    const path = await window.richplanner.pickFile('report');
    if (!path) {
      return;
    }
    setBusy(true);
    try {
      setPreviews(await previewReport(path));
      setResults([]);
    } catch (e) {
      setPreviews([]);
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  function imported(preview: Preview, result: ImportResult) {
    setPreviews((current) => current.filter((item) => item.previewId !== preview.previewId));
    setResults((current) => [...current, { fileName: preview.fileName, result }]);
    reloadHistory();
  }

  return (
    <>
      <div className="card">
        <h2>Import raportu XTB</h2>
        <p className="muted">
          Wybierz raport w formacie .xlsx albo archiwum .zip z raportami. Najpierw zobaczysz podgląd, nic nie jest
          zapisywane, dopóki nie klikniesz „Importuj”. Ten sam raport nie zaimportuje się drugi raz.
        </p>
        <button className="btn primary" onClick={chooseFile} disabled={busy}>
          {busy ? 'Wczytywanie…' : 'Wybierz plik raportu…'}
        </button>
        {error && <Notice kind="fail" where="Wybór pliku raportu">{error}</Notice>}
      </div>

      {results.map(({ fileName, result }) => (
        <div className="card success" key={result.batchId}>
          <strong>{fileName}</strong>: zaimportowano. Nowe operacje: {result.operationsAdded}, pominięte duplikaty:{' '}
          {result.operationsSkipped}, pozycje: {result.lotsUpserted}.
          {result.warnings.map((w, i) => (
            <p className="warn" key={i}>
              {w.location}: {w.message}
            </p>
          ))}
        </div>
      ))}

      {previews.map((preview) => (
        <PreviewCard key={preview.previewId} preview={preview} onImported={(result) => imported(preview, result)} />
      ))}

      <div className="card">
        <h2>Historia importów</h2>
        {history.length === 0 ? (
          <p className="muted">Nie zaimportowano jeszcze żadnego raportu.</p>
        ) : (
          <table>
            <thead>
              <tr>
                <th>Zaimportowano</th>
                <th>Plik</th>
                <th>Konto</th>
                <th>Stan na</th>
                <th>Wynik</th>
              </tr>
            </thead>
            <tbody>
              {history.map((entry) => (
                <tr key={entry.id}>
                  <td>{fmtDateTime(entry.importedAt)}</td>
                  <td>{entry.fileName}</td>
                  <td>{entry.accountName}</td>
                  <td>{fmtDate(entry.asOf)}</td>
                  <td className={entry.status === 'COMPLETED' ? 'ok' : 'fail'}>
                    {entry.status === 'COMPLETED' ? 'zakończony' : `nieudany: ${entry.message ?? ''}`}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </>
  );
}

function PreviewCard({ preview, onImported }: { preview: Preview; onImported: (result: ImportResult) => void }) {
  const [accountName, setAccountName] = useState(preview.accountName);
  const [accountType, setAccountType] = useState<string>(preview.accountType);
  const [currencies, setCurrencies] = useState<Record<string, string>>(
    Object.fromEntries(
      preview.instruments.filter((item) => !item.existing).map((item) => [item.ticker, item.currency]),
    ),
  );
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function doImport() {
    setError(null);
    setBusy(true);
    try {
      onImported(
        await commitImport({
          previewId: preview.previewId,
          accountType,
          accountName,
          instrumentCurrencies: currencies,
        }),
      );
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  }

  const errors = preview.issues.filter((issue) => issue.severity === 'ERROR');
  const warnings = preview.issues.filter((issue) => issue.severity === 'WARNING');

  return (
    <div className="card">
      <header className="card-head">
        <h2>{preview.fileName}</h2>
        <span className={preview.canImport ? 'badge ok-badge' : 'badge fail-badge'}>
          {preview.alreadyImported ? 'już zaimportowany' : preview.canImport ? 'gotowy do importu' : 'zablokowany'}
        </span>
      </header>

      <div className="mini-stats">
        <Fact label="Konto" value={preview.accountNumber ?? '—'} />
        <Fact label="Zakres dat" value={`${fmtDate(preview.dateFrom)} – ${fmtDate(preview.dateTo)}`} />
        <Fact label="Nowe operacje" value={String(preview.newOperations)} />
        <Fact label="Już zapisane" value={String(preview.duplicateOperations)} />
        <Fact label="Pozycje otwarte" value={String(preview.openPositions)} />
        <Fact label="Pozycje zamknięte" value={String(preview.closedPositions)} />
        <Fact label="Gotówka" value={fmtMoney(preview.cashTotal)} />
      </div>

      {errors.map((issue, i) => (
        <p className="fail" key={`e${i}`}>
          {issue.location}: {issue.message}
        </p>
      ))}
      {warnings.map((issue, i) => (
        <p className="warn" key={`w${i}`}>
          {issue.location}: {issue.message}
        </p>
      ))}

      {preview.canImport && (
        <>
          <h3>Konto w aplikacji</h3>
          <p className="muted small">
            Jak ma się nazywać to konto na liście i jakiego jest rodzaju. IKE ma osobne zasady podatkowe w symulacjach.
          </p>
          <div className="form row">
            <label>
              Nazwa konta
              <input value={accountName} disabled={preview.accountKnown} onChange={(e) => setAccountName(e.target.value)} />
            </label>
            <label>
              <span>Rodzaj konta<Help term="ike" /></span>
              <select value={accountType} disabled={preview.accountKnown} onChange={(e) => setAccountType(e.target.value)}>
                <option value="STANDARD">zwykłe (bez IKE)</option>
                <option value="IKE">IKE</option>
              </select>
            </label>
          </div>
          {preview.accountKnown && <p className="muted small">Konto już istnieje, nazwa i rodzaj nie zostaną zmienione.</p>}

          {preview.instruments.length > 0 && (
            <>
              <h3>Waluta instrumentów</h3>
              <p className="muted small">
                To waluta, w której instrument jest notowany na giełdzie, np. ISAC.UK kupujesz za USD. XTB sam
                przelicza Twoje złotówki na tę walutę przy zakupie. Gotówka i wartości w aplikacji zostają w PLN, tak
                jak w raporcie. Walutę zgadujemy z końcówki tickera (ETF z końcówką .UK to USD), więc zwykle nic nie
                trzeba zmieniać.
              </p>
              <table>
                <thead>
                  <tr>
                    <th>Instrument</th>
                    <th>Waluta notowania<Help term="quoteCurrency" /></th>
                  </tr>
                </thead>
                <tbody>
                  {preview.instruments.map((item) => (
                    <tr key={item.ticker}>
                      <td>
                        <strong>{item.ticker}</strong>
                        <div className="muted small">{item.name}</div>
                      </td>
                      <td>
                        {item.existing ? (
                          <span>
                            {item.currency} <span className="muted small">(już w bazie; zmienisz ją na karcie instrumentu)</span>
                          </span>
                        ) : (
                          <>
                            <CurrencySelect
                              className="currency-input"
                              label={`Waluta notowania: ${item.ticker}`}
                              value={currencies[item.ticker] ?? ''}
                              allowEmpty
                              onChange={(currency) => setCurrencies((current) => ({ ...current, [item.ticker]: currency }))}
                            />
                            {!item.guessed && <span className="warn small"> nie rozpoznano, sprawdź</span>}
                          </>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </>
          )}

          <div className="actions">
            <button className="btn primary" onClick={doImport} disabled={busy}>
              {busy ? 'Importowanie…' : 'Importuj'}
            </button>
          </div>
          {error && <Notice kind="fail" where="Import raportu">{error}</Notice>}
        </>
      )}
    </div>
  );
}

function Fact({ label, value }: { label: string; value: string }) {
  return (
    <div className="stat">
      <div className="muted small">{label}</div>
      <div>{value}</div>
    </div>
  );
}
