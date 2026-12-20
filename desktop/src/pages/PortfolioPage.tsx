import { useCallback, useEffect, useState } from 'react';
import Help from '../help/Help';
import { fetchPortfolio, type AccountView, type Portfolio } from '../api';
import { fmtDate, fmtMoney, fmtPercent, fmtQuantity, isZero, signClass } from '../format';
import Tile from '../components/Tile';
import InstrumentDialog from './InstrumentDialog';

type Props = { onNavigate: (page: string) => void };

/** The real portfolio exactly as the latest imports describe it. Nothing on this page is a forecast. */
export default function PortfolioPage({ onNavigate }: Props) {
  const [portfolio, setPortfolio] = useState<Portfolio | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [openInstrument, setOpenInstrument] = useState<number | null>(null);

  const reload = useCallback(() => {
    fetchPortfolio()
      .then(setPortfolio)
      .catch((e: Error) => setError(e.message));
  }, []);

  useEffect(reload, [reload]);

  if (error) {
    return <p className="fail">{error}</p>;
  }
  if (!portfolio) {
    return <p className="muted">Wczytywanie…</p>;
  }
  if (portfolio.accounts.length === 0) {
    return (
      <div className="card empty">
        <h2>Brak danych</h2>
        <p className="muted">Portfel jest pusty. Zaimportuj raport z XTB (.xlsx albo .zip), a pojawią się tu pozycje i gotówka.</p>
        <button className="btn primary" onClick={() => onNavigate('import')}>
          Przejdź do importu
        </button>
      </div>
    );
  }

  const { totals } = portfolio;
  return (
    <>
      <p className="muted small">
        Dane rzeczywiste z raportów, wycena na {fmtDate(totals.oldestAsOf)}. Zysk jest brutto, przed podatkiem.
      </p>

      <div className="tiles">
        <Tile label="Wartość majątku" help="netWorth" value={fmtMoney(totals.netWorth)} />
        <Tile label="Pozycje" value={fmtMoney(totals.positionsValue)} />
        <Tile label="Gotówka" value={fmtMoney(totals.cash)} />
        <Tile label="Wpłacony kapitał" help="capital" value={fmtMoney(totals.capital)} />
        <Tile help="profit" label="Zysk brutto"
          value={fmtMoney(totals.profit)}
          sub={fmtPercent(totals.profitRatio)}
          tone={signClass(totals.profit)}
        />
      </div>

      {!isZero(totals.transfersImbalance) && (
        <p className="warn">
          Przelewy między kontami nie sumują się do zera ({fmtMoney(totals.transfersImbalance)}). Prawdopodobnie brakuje
          raportu drugiego konta, więc wartość majątku i zysk mogą być niepełne.
        </p>
      )}

      {portfolio.accounts.map((account) => (
        <AccountSection key={account.id} account={account} onOpenInstrument={setOpenInstrument} />
      ))}

      {openInstrument !== null && (
        <InstrumentDialog instrumentId={openInstrument} onClose={() => setOpenInstrument(null)} onSaved={reload} />
      )}
    </>
  );
}

function AccountSection({
  account,
  onOpenInstrument,
}: {
  account: AccountView;
  onOpenInstrument: (id: number) => void;
}) {
  return (
    <section className="card">
      <header className="card-head">
        <h2>
          {account.name} {account.type === 'IKE' && <span className="badge">IKE</span>}
        </h2>
        <span className="muted small">
          konto {account.xtbNumber} · wycena z {fmtDate(account.asOf)}
        </span>
      </header>

      <div className="mini-stats">
        <Stat label="Wartość" value={fmtMoney(account.netWorth)} />
        <Stat label="Pozycje" value={fmtMoney(account.positionsValue)} />
        <Stat label="Gotówka" value={fmtMoney(account.cash)} />
        <Stat label="Wpłaty" value={fmtMoney(account.deposits)} />
        <Stat label="Wypłaty" value={fmtMoney(account.withdrawals)} />
        <Stat label="Przelewy między kontami" value={fmtMoney(account.transfersNet)} />
        <Stat
          label="Zysk brutto"
          value={`${fmtMoney(account.profit)} (${fmtPercent(account.profitRatio)})`}
          tone={signClass(account.profit)}
        />
      </div>

      <table>
        <thead>
          <tr>
            <th>Instrument</th>
            <th className="num">Ilość</th>
            <th className="num">Wartość</th>
            <th className="num">Udział</th>
            <th className="num">Zysk</th>
            <th>Waluta notowania<Help term="quoteCurrency" /></th>
            <th />
          </tr>
        </thead>
        <tbody>
          {account.holdings.map((holding) => (
            <tr key={holding.instrumentId}>
              <td>
                <strong>{holding.ticker}</strong>
                <div className="muted small">{holding.name}</div>
              </td>
              <td className="num">{fmtQuantity(holding.volume)}</td>
              <td className="num">{fmtMoney(holding.value)}</td>
              <td className="num">{fmtPercent(holding.share)}</td>
              <td className={`num ${signClass(holding.netProfit)}`}>{fmtMoney(holding.netProfit)}</td>
              <td>{holding.currency ?? '—'}</td>
              <td className="num">
                <button className="btn small-btn" onClick={() => onOpenInstrument(holding.instrumentId)}>
                  Karta
                </button>
              </td>
            </tr>
          ))}
          {account.holdings.length === 0 && (
            <tr>
              <td colSpan={7} className="muted">
                Brak otwartych pozycji.
              </td>
            </tr>
          )}
        </tbody>
      </table>
      <p className="muted small">
        Wartości i zysk są w PLN, tak jak w raporcie XTB. Waluta notowania to waluta giełdy instrumentu (np. USD dla
        ISAC.UK); zmienisz ją na karcie instrumentu.
      </p>
    </section>
  );
}

function Stat({ label, value, tone }: { label: string; value: string; tone?: string }) {
  return (
    <div className="stat">
      <div className="muted small">{label}</div>
      <div className={tone}>{value}</div>
    </div>
  );
}
