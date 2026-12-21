import { useEffect, useMemo, useState, type ReactNode } from 'react';
import {
  deletePriceSeries,
  downloadFx,
  downloadPrices,
  fetchHistoryStats,
  fetchMarket,
  fetchPortfolio,
  fetchSetting,
  importPriceCsv,
  runBacktest,
  saveSetting,
  searchSymbols,
  type BacktestResponse,
  type MarketOverview,
  type Portfolio,
  type PriceSeries,
  type StatsResponse,
  type SymbolCandidate,
} from '../api';
import { useChartTheme } from '../charts/chartTheme';
import Chart from '../charts/Chart';
import ChartCard from '../components/ChartCard';
import CurrencySelect from '../components/CurrencySelect';
import Notice from '../components/Notice';
import PercentChoice from '../components/PercentChoice';
import Tile from '../components/Tile';
import { fmtDate, fmtDateTime, fmtMoney, fmtPercent, percentToFraction, signClass } from '../format';
import Help from '../help/Help';
import type { TermKey } from '../help/glossary';
import { DEFAULT_FORM, REGULAR_TAX_PERCENT } from '../simulator/form';

type Props = { onNavigate: (page: string) => void };

const SOURCE_LABELS = { YAHOO: 'Yahoo Finance', CSV: 'Plik CSV' } as const;
const money = (value: number) => fmtMoney(String(value));

function Field({
  label,
  hint,
  help,
  error,
  children,
}: {
  label: string;
  hint?: string;
  help?: TermKey;
  /** Marks the field and says what is wrong with it. */
  error?: string;
  children: ReactNode;
}) {
  return (
    <label className={error ? 'sim-field has-error' : 'sim-field'}>
      <span>
        {label}
        {help && <Help term={help} />}
      </span>
      {children}
      {error ? <span className="field-error">{error}</span> : hint && <span className="hint">{hint}</span>}
    </label>
  );
}

type Section = 'prices' | 'fx' | 'series' | 'test';
type Method = 'YAHOO' | 'CSV';
const SECTION_NAMES: Record<Section, string> = {
  prices: 'Notowania instrumentu',
  fx: 'Kurs waluty',
  series: 'Zapisane dane',
  test: 'Test regularnego kupowania',
};

/**
 * "What would have happened" on real prices. Prices are stored on this computer; the internet is used only
 * when the user presses a download button, and only for the time of that download.
 */
export default function HistoricalTest({ onNavigate }: Props) {
  const [market, setMarket] = useState<MarketOverview | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);

  const [instrumentId, setInstrumentId] = useState<number | null>(null);
  const [symbol, setSymbol] = useState('');
  const [csvCurrency, setCsvCurrency] = useState('');
  const [fxCurrency, setFxCurrency] = useState('USD');
  const [candidates, setCandidates] = useState<SymbolCandidate[] | null>(null);
  const [method, setMethod] = useState<Method>(() => (localStorage.getItem('history.method') === 'CSV' ? 'CSV' : 'YAHOO'));
  const [where, setWhere] = useState<Section | null>(null);
  const [triedPrices, setTriedPrices] = useState(false);
  const [triedTest, setTriedTest] = useState(false);

  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [initial, setInitial] = useState('0');
  const [monthly, setMonthly] = useState('500');
  const [tax, setTax] = useState(REGULAR_TAX_PERCENT);
  const [amountSource, setAmountSource] = useState<'manual' | 'portfolio'>('manual');
  const [scope, setScope] = useState('ALL');
  const [part, setPart] = useState<'BOTH' | 'ASSETS' | 'CASH'>('BOTH');
  const [portfolio, setPortfolio] = useState<Portfolio | null>(null);
  const [inflation, setInflation] = useState('3');

  const [backtest, setBacktest] = useState<BacktestResponse | null>(null);
  const [stats, setStats] = useState<StatsResponse | null>(null);

  const reload = () =>
    fetchMarket()
      .then((overview) => {
        setMarket(overview);
        setInstrumentId((current) => current ?? overview.instruments[0]?.id ?? null);
        return overview;
      })
      .catch((e: Error) => setError(e.message));

  useEffect(() => {
    void reload();
    fetchPortfolio()
      .then(setPortfolio)
      .catch(() => setPortfolio(null));
  }, []);

  // The amount your portfolio holds, in zloty, as of the date of its latest report.
  const portfolioAccounts = portfolio?.accounts ?? [];
  const chosenAccounts = scope === 'ALL' ? portfolioAccounts : portfolioAccounts.filter((account) => String(account.id) === scope);
  const portfolioAmount = chosenAccounts
    .reduce((sum, account) => sum + Number(part === 'ASSETS' ? account.positionsValue : part === 'CASH' ? account.cash : account.netWorth), 0)
    .toFixed(2);
  const portfolioAsOf = chosenAccounts.map((account) => account.asOf).filter((date): date is string => date !== null).sort()[0] ?? null;

  const chooseScope = (next: string) => {
    setScope(next);
    // A single IKE is assumed tax-free for qualifying withdrawals, a regular account pays tax on gains.
    const account = portfolioAccounts.find((candidate) => String(candidate.id) === next);
    if (account) {
      setTax(account.type === 'IKE' ? '0' : REGULAR_TAX_PERCENT);
    }
  };

  const chooseMethod = (next: Method) => {
    setMethod(next);
    localStorage.setItem('history.method', next);
    setWhere(null);
  };

  const instrument = market?.instruments.find((i) => i.id === instrumentId) ?? null;
  const priceSeries = market?.series.find((s) => s.kind === 'PRICE' && s.instrumentId === instrumentId) ?? null;

  useEffect(() => {
    if (instrument) {
      setSymbol(priceSeries?.symbol && priceSeries.source === 'YAHOO' ? priceSeries.symbol : instrument.suggestedSymbol);
      setCsvCurrency(priceSeries?.currency ?? instrument.currency ?? 'USD');
      if (instrument.currency && instrument.currency !== 'PLN') {
        setFxCurrency(instrument.currency);
      }
    }
    setBacktest(null);
    setStats(null);
    setCandidates(null);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [instrumentId, market?.instruments.length]);

  const run = async (name: string, section: Section, work: () => Promise<unknown>) => {
    setError(null);
    setMessage(null);
    setWhere(section);
    setBusy(name);
    try {
      await work();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(null);
      await reload();
    }
  };

  if (!market) {
    return error ? <p className="fail">{error}</p> : <p className="muted">Wczytywanie…</p>;
  }
  if (market.instruments.length === 0) {
    return (
      <div className="card empty">
        <h2>Brak instrumentów</h2>
        <p className="muted">Test na danych historycznych dotyczy instrumentów z Twojego portfela. Zaimportuj najpierw raport XTB.</p>
        <button className="btn primary" onClick={() => onNavigate('import')}>
          Przejdź do importu
        </button>
      </div>
    );
  }

  const confirmDownload = (what: string, who: string) =>
    window.confirm(
      `${what}\n\nPotrzebne jest połączenie z internetem. Włącz je teraz, jeśli jest wyłączone.\n` +
        `Aplikacja wyśle tylko symbol („${who}”), bez żadnych Twoich danych, a po pobraniu sama przestanie korzystać z sieci.\n\nKontynuować?`,
    );

  const download = () => {
    if (symbol.trim() === '') {
      setTriedPrices(true);
      return;
    }
    if (!instrument || !confirmDownload(`Pobrać notowania ${instrument.ticker} z Yahoo Finance?`, symbol.trim())) {
      return;
    }
    void run('download', 'prices', async () => {
      const requested = symbol.trim();
      const series = await downloadPrices(instrument.id, requested);
      setSymbol(series.symbol);
      const changed = series.symbol !== requested ? ` Yahoo nie znało „${requested}”, więc użyto ${series.symbol}.` : '';
      setMessage(`Pobrano ${series.count} notowań ${series.symbol} (${fmtDate(series.from)} – ${fmtDate(series.to)}).${changed} Symbol zapamiętano. Połączenie z siecią zostało zamknięte.`);
    });
  };

  const findSymbol = () => {
    if (!instrument) {
      return;
    }
    const query = instrument.ticker.includes('.') ? instrument.ticker.slice(0, instrument.ticker.lastIndexOf('.')) : instrument.ticker;
    if (!confirmDownload(`Wyszukać „${query}” w Yahoo Finance?`, query)) {
      return;
    }
    void run('search', 'prices', async () => {
      const found = await searchSymbols(query);
      setCandidates(found);
      if (found.length === 0) {
        setMessage(`Yahoo Finance nie znalazło niczego dla „${query}”. Połączenie z siecią zostało zamknięte.`);
      }
    });
  };

  const downloadRate = () => {
    const currency = fxCurrency.trim().toUpperCase();
    if (!confirmDownload(`Pobrać kurs ${currency}/PLN z Yahoo Finance?`, `${currency}PLN=X`)) {
      return;
    }
    void run('fx', 'fx', async () => {
      const series = await downloadFx(currency);
      setMessage(`Pobrano kurs ${currency}/PLN: ${series.count} notowań. Połączenie z siecią zostało zamknięte.`);
    });
  };

  const loadCsv = (forInstrument: boolean) =>
    void run('csv', forInstrument ? 'prices' : 'fx', async () => {
      const path = await window.richplanner.pickFile('csv');
      if (!path) {
        return;
      }
      const currency = forInstrument ? csvCurrency : fxCurrency;
      const series = await importPriceCsv(forInstrument ? instrument!.id : null, currency, path);
      setMessage(`Wczytano ${series.count} notowań z pliku (${fmtDate(series.from)} – ${fmtDate(series.to)}).`);
    });

  const remove = (series: PriceSeries) => {
    const name = series.kind === 'FX' ? `kurs ${series.currency}/PLN` : `notowania ${market.instruments.find((i) => i.id === series.instrumentId)?.ticker ?? ''}`;
    if (window.confirm(`Usunąć ${name} z tego komputera? Dane portfela nie zostaną zmienione, a dane można pobrać ponownie.`)) {
      void run('delete', 'series', async () => {
        await deletePriceSeries(series.id);
        setBacktest(null);
        setStats(null);
      });
    }
  };

  const isNumber = (text: string) => text.trim() === '' || Number.isFinite(Number(text.trim().replace(/\s/g, '').replace(',', '.')));
  const isNegative = (text: string) => Number(text.trim().replace(/\s/g, '').replace(',', '.')) < 0;
  const testErrors: Partial<Record<'from' | 'to' | 'initial' | 'monthly' | 'tax' | 'inflation', string>> = {};
  if (from && to && from > to) {
    testErrors.from = 'Data początkowa jest późniejsza niż końcowa.';
    testErrors.to = 'Data końcowa jest wcześniejsza niż początkowa.';
  }
  if (amountSource === 'manual' && (!isNumber(initial) || isNegative(initial))) {
    testErrors.initial = 'Wpisz liczbę nie mniejszą od zera, np. 10000.';
  }
  if (!isNumber(monthly) || isNegative(monthly)) {
    testErrors.monthly = 'Wpisz liczbę nie mniejszą od zera, np. 500.';
  }
  if (percentToFraction(tax) === null) {
    testErrors.tax = 'Podaj procent, np. 19.';
  }
  if (percentToFraction(inflation) === null) {
    testErrors.inflation = 'Podaj procent, np. 3.';
  }
  const shown = (key: keyof typeof testErrors) => (triedTest ? testErrors[key] : undefined);

  const calculate = () => {
    if (Object.keys(testErrors).length > 0) {
      setTriedTest(true);
      setError('Popraw zaznaczone na czerwono pola.');
      setMessage(null);
      setWhere('test');
      return;
    }
    runCalculation();
  };

  const runCalculation = () =>
    void run('backtest', 'test', async () => {
      if (!instrument) {
        return;
      }
      const request = {
        instrumentId: instrument.id,
        from: from || null,
        to: to || null,
        initialAmount: amountSource === 'portfolio' ? portfolioAmount : money2(initial),
        monthlyContribution: money2(monthly),
        taxRate: percentToFraction(tax) ?? '0',
        annualInflation: percentToFraction(inflation) ?? '0',
      };
      const [result, summary] = await Promise.all([runBacktest(request), fetchHistoryStats(instrument.id)]);
      setBacktest(result);
      setStats(summary);
    });

  const useInSimulator = (cagr: string | null) =>
    void run('use', 'test', async () => {
      if (!cagr) {
        return;
      }
      const saved = await fetchSetting('simulator.form');
      const base = saved ? (JSON.parse(saved) as Record<string, unknown>) : {};
      const percent = String(Math.round(Number(cagr) * 1000) / 10);
      await saveSetting('simulator.form', JSON.stringify({ ...DEFAULT_FORM, ...base, ret: percent, threeScenarios: true }));
      onNavigate('simulator');
    });

  const notice = (section: Section) =>
    where === section ? (
      <>
        {error && (
          <Notice kind="fail" where={SECTION_NAMES[section]}>
            {error}
          </Notice>
        )}
        {message && (
          <Notice kind="ok" where={SECTION_NAMES[section]}>
            {message}
          </Notice>
        )}
      </>
    ) : null;

  const symbolError = triedPrices && symbol.trim() === '' ? 'Podaj symbol, np. ISAC.L, albo użyj „Znajdź symbol”.' : undefined;
  const needsRate = instrument?.currency !== 'PLN';

  return (
    <>
      <p className="muted small">
        Tu sprawdzasz, co dałoby regularne kupowanie wybranego instrumentu w przeszłości, na prawdziwych cenach. To nie jest prognoza.
        Najpierw wybierz, skąd wziąć dane. Yahoo Finance wymaga internetu tylko na czas pobrania, plik CSV nie wymaga go wcale.
      </p>

      <section className="card">
        <h2>
          Dane historyczne
          <Help term="backtest" />
        </h2>
        <p className="small">
          Połączenie z internetem:{' '}
          <strong className={market.network.state === 'OPEN' ? 'warn' : 'ok'}>
            {market.network.state === 'OPEN' ? 'otwarte (trwa pobieranie)' : 'zamknięte'}
          </strong>
          {market.network.lastUsedAt && (
            <span className="muted"> · ostatnio użyte {fmtDateTime(market.network.lastUsedAt)} ({market.network.lastPurpose})</span>
          )}
        </p>

        <div className="method-pick">
          <span className="muted small">Skąd wziąć dane</span>
          <div className="seg" role="group" aria-label="Skąd wziąć dane">
            <button className={method === 'YAHOO' ? 'seg-item active' : 'seg-item'} aria-pressed={method === 'YAHOO'} onClick={() => chooseMethod('YAHOO')}>
              Yahoo Finance
              <span className="net-tag">wymaga internetu</span>
            </button>
            <button className={method === 'CSV' ? 'seg-item active' : 'seg-item'} aria-pressed={method === 'CSV'} onClick={() => chooseMethod('CSV')}>
              Plik CSV
              <span className="net-tag offline">bez internetu</span>
            </button>
          </div>
        </div>
        <p className="muted small">
          {method === 'YAHOO'
            ? 'Aplikacja pobierze dane z Yahoo Finance, bez konta. Wyśle tylko symbol, bez żadnych Twoich danych, a po pobraniu sama zamknie połączenie.'
            : 'Wczytasz plik z notowaniami, który pobrałeś sam (np. ze Stooq albo Yahoo Finance). Aplikacja nie łączy się wtedy z internetem.'}
        </p>

        <div className="subsection">
          <h3>1. Notowania instrumentu</h3>
          <div className="sim-grid">
            <Field label="Instrument">
              <select value={instrumentId ?? ''} onChange={(e) => setInstrumentId(Number(e.target.value))}>
                {market.instruments.map((item) => (
                  <option key={item.id} value={item.id}>
                    {item.ticker} · {item.name}
                  </option>
                ))}
              </select>
            </Field>
            {method === 'YAHOO' ? (
              <Field
                label="Symbol w Yahoo Finance"
                error={symbolError}
                hint={
                  instrument?.remembered
                    ? 'Zapamiętany symbol, który ostatnio zadziałał.'
                    : 'Podpowiedź z tickera XTB (np. ISAC.UK to ISAC.L). Jeśli Yahoo go nie zna, aplikacja sama spróbuje innych zapisów.'
                }
              >
                <div className="input-with-action">
                  <input value={symbol} onChange={(e) => setSymbol(e.target.value)} />
                  <button type="button" className="btn" disabled={busy !== null} onClick={findSymbol} title="Wyszukuje symbol w Yahoo Finance. Wymaga internetu.">
                    {busy === 'search' ? 'Szukam…' : 'Znajdź symbol'}
                  </button>
                </div>
              </Field>
            ) : (
              <Field label="Waluta notowań w pliku" hint="Waluta, w której jest notowany instrument, np. USD dla ISAC.UK.">
                <CurrencySelect value={csvCurrency} onChange={setCsvCurrency} label="Waluta notowań w pliku" />
              </Field>
            )}
          </div>
          {method === 'YAHOO' ? (
            <div className="sim-row">
              <button className="btn primary" disabled={busy !== null} onClick={download}>
                {busy === 'download' ? 'Pobieram…' : 'Pobierz notowania'}
              </button>
              <span className="net-tag">wymaga internetu</span>
            </div>
          ) : (
            <>
              <div className="sim-row">
                <button className="btn primary" disabled={busy !== null || csvCurrency === ''} onClick={() => loadCsv(true)}>
                  Wczytaj notowania z pliku CSV…
                </button>
                <span className="net-tag offline">bez internetu</span>
              </div>
              <details className="small">
                <summary>Jak pobrać dane ze Stooq</summary>
                <p className="muted small">
                  Stooq nie pozwala pobierać danych automatycznie: jego strona wymaga weryfikacji w przeglądarce, a jej obchodzenie przez aplikację
                  byłoby obejściem zabezpieczenia przed botami, więc tego nie robię. Dane ze Stooq wczytasz ręcznie:
                </p>
                <ol className="muted small">
                  <li>W przeglądarce otwórz stooq.pl i wyszukaj symbol w zapisie Stooq (np. isac.uk, spy.us, vwce.de).</li>
                  <li>Wejdź w dane historyczne, wybierz interwał dzienny i najdłuższy okres, a pod tabelą pobierz dane w formacie CSV.</li>
                  <li>Tu wybierz walutę notowań z pliku (np. USD) i kliknij „Wczytaj notowania z pliku CSV…”.</li>
                </ol>
                <p className="muted small">
                  Plik ze Stooq nie ma ceny skorygowanej o dywidendy, więc przy funduszach dystrybucyjnych test pominie dywidendy. Dla funduszy
                  akumulacyjnych różnica jest znikoma.
                </p>
              </details>
            </>
          )}
          {method === 'YAHOO' && candidates && candidates.length > 0 && (
            <div className="card">
              <p className="muted small">
                Znalezione notowania. Wybierz linię giełdy w tej samej walucie, w której kupujesz ten instrument ({instrument?.currency ?? 'nieznana'}).
              </p>
              <table>
                <tbody>
                  {candidates.map((candidate) => (
                    <tr key={candidate.symbol}>
                      <td>{candidate.symbol}</td>
                      <td>{candidate.name}</td>
                      <td>{candidate.exchange}</td>
                      <td className="num">
                        <button
                          className="btn small-btn"
                          onClick={() => {
                            setSymbol(candidate.symbol);
                            setCandidates(null);
                          }}
                        >
                          Użyj
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
          {notice('prices')}
        </div>

        <div className="subsection">
          <h3>
            2. Kurs waluty<Help term="fxHistory" />
          </h3>
          {!needsRate ? (
            <p className="muted small">Ten instrument jest notowany w PLN, więc kurs waluty nie jest potrzebny.</p>
          ) : (
            <>
              <p className="muted small">Potrzebny do przeliczenia cen na złote. Pobierz albo wczytaj kurs dla waluty, w której notowany jest instrument.</p>
              <div className="sim-row">
                <label className="inline">
                  <CurrencySelect value={fxCurrency} onChange={setFxCurrency} label="Waluta kursu" exclude={['PLN']} />
                  /PLN
                </label>
                {method === 'YAHOO' ? (
                  <>
                    <button className="btn" disabled={busy !== null} onClick={downloadRate}>
                      {busy === 'fx' ? 'Pobieram…' : 'Pobierz kurs'}
                    </button>
                    <span className="net-tag">wymaga internetu</span>
                  </>
                ) : (
                  <>
                    <button className="btn" disabled={busy !== null} onClick={() => loadCsv(false)}>
                      Wczytaj kurs z pliku CSV…
                    </button>
                    <span className="net-tag offline">bez internetu</span>
                  </>
                )}
              </div>
              {method === 'CSV' && <p className="muted small">Kurs ze Stooq ma symbol w rodzaju usdpln.</p>}
            </>
          )}
          {notice('fx')}
        </div>

        <div className="subsection">
          <h3>Zapisane dane</h3>
          {market.series.length === 0 ? (
            <p className="muted small">Nie ma jeszcze żadnych danych historycznych.</p>
          ) : (
            <table>
              <thead>
                <tr>
                  <th>Dane</th>
                  <th>Źródło</th>
                  <th>Okres</th>
                  <th className="num">Notowań</th>
                  <th>Pobrano</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {market.series.map((series) => (
                  <tr key={series.id}>
                    <td>
                      {series.kind === 'FX'
                        ? `Kurs ${series.currency}/PLN`
                        : `${market.instruments.find((i) => i.id === series.instrumentId)?.ticker ?? ''} (${series.currency})`}
                    </td>
                    <td>
                      {SOURCE_LABELS[series.source]}
                      <div className="muted small">{series.symbol}</div>
                    </td>
                    <td>
                      {fmtDate(series.from)} – {fmtDate(series.to)}
                    </td>
                    <td className="num">{series.count}</td>
                    <td>{fmtDateTime(series.fetchedAt)}</td>
                    <td className="num">
                      <button className="btn remove small-btn" disabled={busy !== null} onClick={() => remove(series)}>
                        Usuń
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
          {notice('series')}
        </div>
      </section>
      <section className="card">
        <h2>Test: regularne kupowanie w przeszłości</h2>
        <p className="muted small">
          W pierwszym dniu handlowym każdego miesiąca kupujesz za wpłatę po cenie z tego dnia (w złotych, według kursu z tego dnia).
          Używamy cen skorygowanych o dywidendy<Help term="adjustedPrice" />. Wybrany instrument: <strong>{instrument?.ticker}</strong>.
        </p>
        <div className="sim-grid">
          <Field label="Od (puste = od początku danych)" error={shown('from')}>
            <input type="date" value={from} onChange={(e) => setFrom(e.target.value)} />
          </Field>
          <Field label="Do (puste = do końca danych)" error={shown('to')}>
            <input type="date" value={to} onChange={(e) => setTo(e.target.value)} />
          </Field>
          <Field label="Kwota początkowa" hint="Jednorazowy zakup w pierwszym dniu okresu. To test „co by było, gdybym tak zaczął”, a nie historia Twojego portfela.">
            <select value={amountSource} onChange={(e) => setAmountSource(e.target.value as 'manual' | 'portfolio')}>
              <option value="manual">Wpiszę kwotę</option>
              <option value="portfolio" disabled={portfolioAccounts.length === 0}>
                Tyle, ile mam w portfelu
              </option>
            </select>
          </Field>
          {amountSource === 'portfolio' ? (
            <>
              <Field label="Z którego konta">
                <select value={scope} onChange={(e) => chooseScope(e.target.value)}>
                  <option value="ALL">Wszystkie konta</option>
                  {portfolioAccounts.map((account) => (
                    <option key={account.id} value={String(account.id)}>
                      {account.name}
                      {account.type === 'IKE' ? ' (IKE)' : ''}
                    </option>
                  ))}
                </select>
              </Field>
              <Field label="Co wliczyć">
                <select value={part} onChange={(e) => setPart(e.target.value as 'BOTH' | 'ASSETS' | 'CASH')}>
                  <option value="BOTH">Aktywa i leżąca gotówka</option>
                  <option value="ASSETS">Tylko aktywa (pozycje)</option>
                  <option value="CASH">Tylko leżąca gotówka</option>
                </select>
              </Field>
              <Field label="Kwota (PLN)" hint={portfolioAsOf ? `Stan z raportu z dnia ${fmtDate(portfolioAsOf)}.` : undefined}>
                <input value={fmtMoney(portfolioAmount)} readOnly aria-label="Kwota z portfela" />
              </Field>
            </>
          ) : (
            <Field label="Kwota (PLN)" error={shown('initial')}>
              <input value={initial} onChange={(e) => setInitial(e.target.value)} inputMode="decimal" />
            </Field>
          )}
          <Field label="Wpłata miesięczna (PLN)" error={shown('monthly')}>
            <input value={monthly} onChange={(e) => setMonthly(e.target.value)} inputMode="decimal" />
          </Field>
          <Field label="Podatek od zysku" help="taxAssumption" error={shown('tax')} hint="Założenie do zmiany, nie porada podatkowa. Dla jednego konta IKE ustawia się brak podatku.">
            <PercentChoice
              label="Podatek od zysku"
              value={tax}
              onChange={setTax}
              presets={[
                { value: REGULAR_TAX_PERCENT, label: `Zwykłe konto: ${REGULAR_TAX_PERCENT}% od zysku` },
                { value: '0', label: 'Brak podatku (np. IKE po spełnieniu warunków)' },
              ]}
            />
          </Field>
          <Field label="Inflacja do wartości realnej" help="inflation" error={shown('inflation')} hint="Założenie, nie dane historyczne.">
            <PercentChoice
              label="Inflacja"
              value={inflation}
              onChange={setInflation}
              presets={['0', '2', '2.5', '3', '4', '5', '7', '10'].map((value) => ({ value, label: `${value.replace('.', ',')}% rocznie` }))}
            />
          </Field>
        </div>
        <div className="actions">
          <button className="btn primary" disabled={busy !== null || !priceSeries} onClick={calculate}>
            {busy === 'backtest' ? 'Liczę…' : 'Policz test'}
          </button>
          {!priceSeries && <span className="muted small">Najpierw pobierz albo wczytaj notowania tego instrumentu.</span>}
        </div>
        {notice('test')}
      </section>

      {backtest && <BacktestResults response={backtest} />}
      {stats && <StatsCard stats={stats} onUse={useInSimulator} />}
    </>
  );
}

/** "1 000,50" or "1000.5" as a plain decimal string for the backend; empty means zero. */
function money2(text: string): string {
  const cleaned = text.trim().replace(/\s/g, '').replace(',', '.');
  if (cleaned === '') {
    return '0';
  }
  if (!Number.isFinite(Number(cleaned))) {
    throw new Error('Kwoty muszą być liczbami, np. 500 albo 1000,50.');
  }
  return cleaned;
}

function BacktestResults({ response }: { response: BacktestResponse }) {
  const { series, ink } = useChartTheme();
  const { result } = response;

  const option = useMemo(
    () => ({
      animation: false,
      textStyle: { fontFamily: 'Segoe UI, system-ui, sans-serif' },
      grid: { left: 8, right: 24, top: 16, bottom: 40, containLabel: true },
      legend: { bottom: 0, textStyle: { color: ink.secondary }, icon: 'roundRect', itemWidth: 12, itemHeight: 12 },
      tooltip: { trigger: 'axis', valueFormatter: (v: number) => money(v) },
      xAxis: { type: 'time', axisLine: { lineStyle: { color: ink.axis } }, axisLabel: { color: ink.secondary }, splitLine: { show: false } },
      yAxis: { type: 'value', axisLabel: { color: ink.secondary }, splitLine: { lineStyle: { color: ink.grid } } },
      series: [
        { name: 'Wpłacone', field: 'invested', step: 'end' },
        { name: 'Wartość (brutto)', field: 'value' },
        { name: 'Realnie po podatku', field: 'netRealValue' },
      ].map((item, i) => ({
        name: item.name,
        type: 'line',
        symbol: 'none',
        step: item.step,
        lineStyle: { width: 2, color: series[i] },
        itemStyle: { color: series[i] },
        data: result.points.map((p) => [Date.parse(p.date), Number(p[item.field as 'invested' | 'value' | 'netRealValue'])]),
      })),
    }),
    [result, series, ink],
  );

  const yearly = result.points.filter((p, i) => i === result.points.length - 1 || p.date.slice(5, 7) === '12');
  const rows = yearly.map((p) => [fmtDate(p.date), fmtMoney(p.invested), fmtMoney(p.value), fmtMoney(p.gain), fmtMoney(p.netValue), fmtMoney(p.netRealValue)]);

  return (
    <>
      <div className="forecast-banner">
        <Help term="backtest">TEST NA HISTORII</Help>: {response.instrument}, {fmtDate(result.firstDate)} – {fmtDate(result.lastDate)}. To dane z przeszłości, nie prognoza.
      </div>
      {[...response.notes].map((note) => (
        <p key={note} className="muted small">
          {note}
        </p>
      ))}
      <div className="tiles">
        <Tile label="Wpłacone łącznie" value={fmtMoney(result.totalInvested)} sub={`${result.points.length} miesięcy`} />
        <Tile label="Wartość na koniec (brutto)" help="gross" value={fmtMoney(result.finalValue)} sub={`${response.price.currency}${response.fx ? ' przeliczone na PLN' : ''}`} />
        <Tile label="Przyrost (brutto)" help="growth" value={fmtMoney(result.gain)} tone={signClass(result.gain)} sub="wartość minus wpłaty" />
        <Tile label="Po podatku" help="net" value={fmtMoney(result.netValue)} sub={`podatek ${fmtMoney(result.tax)}`} />
        <Tile label="Realnie po podatku" help="netReal" value={fmtMoney(result.netRealValue)} sub="w cenach z początku okresu" />
        <Tile label="Roczna stopa z Twoich wpłat" help="annualizedReturn" value={fmtPercent(result.annualizedReturn)} sub="przed podatkiem" />
      </div>
      <ChartCard
        title="Wzrost majątku na prawdziwych cenach"
        subtitle="Linie ciągłe, bo to historia. Tabela pokazuje koniec każdego roku i ostatni miesiąc."
        table={{ headers: ['Data', 'Wpłacone', 'Wartość brutto', 'Przyrost', 'Po podatku', 'Realnie po podatku'], rows }}
      >
        <Chart option={option} height={320} label="Test na danych historycznych" />
      </ChartCard>
    </>
  );
}

function StatsCard({ stats, onUse }: { stats: StatsResponse; onUse: (cagr: string | null) => void }) {
  const zloty = stats.inZloty;
  return (
    <section className="card">
      <h2>
        Co mówi historia ceny {stats.instrument}
        <Help term="cagr" />
      </h2>
      <p className="muted small">
        Statystyki z całego okresu danych ({fmtDate(zloty.from)} – {fmtDate(zloty.to)}, {zloty.years} lat). Opisują przeszłość i nie są gwarancją przyszłości.
        Wartości w złotych zawierają zmianę kursu waluty, więc nadają się jako założenie stopy zwrotu w Symulatorze (liczonym w złotych).
      </p>
      <table>
        <thead>
          <tr>
            <th>Miara</th>
            <th className="num">W złotych</th>
            <th className="num">W walucie notowań ({stats.price.currency})</th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <td>Średnioroczny zwrot, cały okres<Help term="cagr" /></td>
            <td className="num">{fmtPercent(zloty.cagr)}</td>
            <td className="num">{fmtPercent(stats.inOwnCurrency.cagr)}</td>
          </tr>
          {zloty.windows.map((window, i) => (
            <tr key={window.years}>
              <td>Ostatnie {window.years} {window.years === 1 ? 'rok' : window.years < 5 ? 'lata' : 'lat'}</td>
              <td className="num">{fmtPercent(window.cagr)}</td>
              <td className="num">{fmtPercent(stats.inOwnCurrency.windows[i]?.cagr)}</td>
            </tr>
          ))}
          <tr>
            <td>Zmienność roczna<Help term="volatility" /></td>
            <td className="num">{fmtPercent(zloty.volatility)}</td>
            <td className="num">{fmtPercent(stats.inOwnCurrency.volatility)}</td>
          </tr>
          <tr>
            <td>Maksymalne obsunięcie<Help term="drawdown" /></td>
            <td className="num">{fmtPercent(zloty.maxDrawdown)}</td>
            <td className="num">{fmtPercent(stats.inOwnCurrency.maxDrawdown)}</td>
          </tr>
        </tbody>
      </table>
      <div className="actions">
        <button className="btn" disabled={!zloty.cagr} onClick={() => onUse(zloty.cagr)}>
          Użyj {fmtPercent(zloty.cagr)} jako stopy zwrotu w Symulatorze
        </button>
        <span className="muted small">Ustawia ogólną stopę zwrotu w Symulatorze. Resztę założeń zostawia bez zmian.</span>
      </div>
    </section>
  );
}