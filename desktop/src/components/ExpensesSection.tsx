import { useEffect, useMemo, useState } from 'react';
import {
  deleteExpenseMonth,
  deleteExpensePurchase,
  fetchExpenseMonth,
  fetchExpenseMonths,
  importExpenses,
  previewExpenses,
  type ExpenseMonth,
  type ExpensePreview,
  type ExpensePurchase,
} from '../api';
import { CATEGORIES } from '../budget/categories';
import { monthLabel } from '../budget/months';
import Chart from '../charts/Chart';
import { useChartTheme } from '../charts/chartTheme';
import { fmtDate, fmtMoney, fmtQuantity } from '../format';
import ChartCard from './ChartCard';
import Notice from './Notice';

const EXAMPLE = `Nazwa produktu;Cena za sztukę;Ilość;Cena razem
Makaron 250 g;7,75;2;15,50
Mleko 1 l;3,49;1;3,49
Ser żółty;42,90;0,345;14,80`;

const today = () => {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`;
};

const money = (value: number) => fmtMoney(String(value));

/**
 * Everyday spending: a receipt or shopping list is read from a CSV file, checked in a preview, and stored item by
 * item. Nothing is stored before the user confirms the preview, and a file with errors cannot be stored at all.
 */
export default function ExpensesSection({ onChanged }: { onChanged?: () => void }) {
  const [months, setMonths] = useState<ExpenseMonth[]>([]);
  const [open, setOpen] = useState<string | null>(null);
  const [purchases, setPurchases] = useState<ExpensePurchase[]>([]);
  const [refresh, setRefresh] = useState(0);

  const [preview, setPreview] = useState<ExpensePreview | null>(null);
  const [path, setPath] = useState('');
  const [date, setDate] = useState(today);
  const [store, setStore] = useState('');
  const [category, setCategory] = useState<string>('Jedzenie');
  const [confirmDuplicate, setConfirmDuplicate] = useState(false);
  const [guessed, setGuessed] = useState(false);

  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState<string | null>(null);

  /** Reloads the lists and tells the page, whose summary counts these purchases. */
  const changed = () => {
    setRefresh((n) => n + 1);
    onChanged?.();
  };

  useEffect(() => {
    fetchExpenseMonths()
      .then(setMonths)
      .catch((e: Error) => setError(e.message));
  }, [refresh]);

  useEffect(() => {
    if (!open) {
      setPurchases([]);
      return;
    }
    fetchExpenseMonth(open)
      .then(setPurchases)
      .catch((e: Error) => setError(e.message));
  }, [open, refresh]);

  const pick = async () => {
    setError(null);
    setSaved(null);
    const chosen = await window.richplanner.pickFile('expenses');
    if (!chosen) {
      return;
    }
    setBusy(true);
    try {
      const result = await previewExpenses(chosen);
      setPreview(result);
      setPath(chosen);
      setConfirmDuplicate(false);
      // The file name may say when and where; when it does not, the defaults stay and nothing is reported.
      setDate(result.suggestedDate ?? today());
      setStore(result.suggestedStore ?? '');
      setGuessed(result.suggestedDate !== null || result.suggestedStore !== null);
    } catch (e) {
      setPreview(null);
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  const save = async () => {
    if (!preview) {
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const stored = await importExpenses({ path, date, store: store.trim(), category, confirmDuplicate });
      setSaved(`Zapisano ${stored.items} pozycji na kwotę ${fmtMoney(stored.total)} (zakupy z dnia ${fmtDate(stored.purchasedOn)}).`);
      setPreview(null);
      setStore('');
      setOpen(stored.purchasedOn.slice(0, 7));
      changed();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  const remove = async (purchase: ExpensePurchase) => {
    const what = `${fmtDate(purchase.purchasedOn)}${purchase.store ? `, ${purchase.store}` : ''} (${purchase.items.length} pozycji)`;
    if (!window.confirm(`Usunąć zakupy z dnia ${what}? Tego nie da się cofnąć.`)) {
      return;
    }
    setError(null);
    try {
      await deleteExpensePurchase(purchase.id);
      setSaved(null);
      changed();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    }
  };

  const removeMonth = async (month: ExpenseMonth) => {
    const what = `${monthLabel(month.month)}: ${month.purchases} zakupów, ${month.items} pozycji, razem ${fmtMoney(month.total)}`;
    if (!window.confirm(`Usunąć wszystkie zakupy z miesiąca (${what})? Tego nie da się cofnąć.`)) {
      return;
    }
    setError(null);
    try {
      await deleteExpenseMonth(month.month);
      setSaved(null);
      if (open === month.month) {
        setOpen(null);
      }
      changed();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    }
  };

  const canSave = preview !== null && preview.errors.length === 0 && preview.items.length > 0 && !busy && (!preview.duplicate || confirmDuplicate);
  const selected = months.find((m) => m.month === open) ?? null;

  return (
    <section className="card">
      <h2>Wydatki codzienne</h2>
      <p className="muted small">
        Wczytaj paragon albo listę zakupów z pliku CSV: każdy wiersz to jeden produkt z nazwą, ceną za sztukę, ilością i ceną razem. Aplikacja pokaże podgląd i zapisze
        zakupy dopiero po Twoim potwierdzeniu. Dane zostają na tym komputerze.
      </p>
      <div className="actions">
        <button className="btn" onClick={pick} disabled={busy}>
          Wczytaj plik CSV
        </button>
      </div>
      <details className="expense-format">
        <summary>Jak ma wyglądać plik?</summary>
        <p className="muted small">
          Cztery kolumny w tej kolejności: nazwa produktu, cena za sztukę, ilość, cena razem. Pierwszy wiersz może być nagłówkiem (wtedy kolumny mogą być w dowolnej
          kolejności). Kwoty mogą mieć przecinek lub kropkę, a przed ilością może stać „x” albo „×”. Separator to średnik, tabulator albo przecinek. Eksport „CSV” z Excela
          działa bez zmian, także w kodowaniu Windows-1250. Wiersz „Suma” albo „Razem” jest pomijany.
        </p>
        <pre className="expense-example">{EXAMPLE}</pre>
      </details>

      {saved && <Notice kind="ok" where="Wydatki codzienne">{saved}</Notice>}
      {error && <Notice kind="fail" where="Wydatki codzienne">{error}</Notice>}

      {preview && (
        <div className="expense-preview">
          <h3>Podgląd: {preview.fileName}</h3>
          <p className="muted small">
            {preview.items.length} pozycji, razem {fmtMoney(preview.total)}
            {preview.encoding !== 'UTF-8' ? `, kodowanie ${preview.encoding}` : ''}.
          </p>

          {preview.errors.length > 0 && (
            <>
              <Notice kind="fail" where="Plik z błędami">
                Nie da się zapisać pliku z błędami. Popraw je w arkuszu i wczytaj plik ponownie.
              </Notice>
              <ul className="expense-notes fail">
                {preview.errors.map((message, index) => (
                  <li key={index}>{message}</li>
                ))}
              </ul>
            </>
          )}
          {preview.warnings.length > 0 && (
            <div className="expense-warnings">
              <strong>Do sprawdzenia</strong>
              <ul className="expense-notes">
                {preview.warnings.map((message, index) => (
                  <li key={index}>{message}</li>
                ))}
              </ul>
            </div>
          )}

          {preview.items.length > 0 && (
            <div className="table-scroll">
              <table>
                <thead>
                  <tr>
                    <th>Produkt</th>
                    <th className="num">Cena za sztukę</th>
                    <th className="num">Ilość</th>
                    <th className="num">Cena razem</th>
                  </tr>
                </thead>
                <tbody>
                  {preview.items.map((item) => (
                    <tr key={item.line}>
                      <td>{item.name}</td>
                      <td className="num">{fmtMoney(item.unitPrice)}</td>
                      <td className="num">{fmtQuantity(item.quantity)}</td>
                      <td className="num">{fmtMoney(item.total)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {guessed && <p className="muted small">Datę lub sklep podpowiedziano z nazwy pliku. Sprawdź je przed zapisem.</p>}
          <div className="expense-fields">
            <label className="sim-field">
              <span>Data zakupów</span>
              <input type="date" value={date} onChange={(e) => setDate(e.target.value)} />
            </label>
            <label className="sim-field">
              <span>Sklep (opcjonalnie)</span>
              <input value={store} onChange={(e) => setStore(e.target.value)} maxLength={60} placeholder="np. Carrefour" />
            </label>
            <label className="sim-field">
              <span>Kategoria wszystkich pozycji</span>
              <select value={category} onChange={(e) => setCategory(e.target.value)}>
                {CATEGORIES.map((name) => (
                  <option key={name} value={name}>
                    {name}
                  </option>
                ))}
              </select>
            </label>
          </div>

          {preview.duplicate && (
            <label className="expense-duplicate">
              <input type="checkbox" checked={confirmDuplicate} onChange={(e) => setConfirmDuplicate(e.target.checked)} />
              <span>
                Plik o takiej samej zawartości został już zapisany jako zakupy z dnia {fmtDate(preview.duplicate.purchasedOn)}
                {preview.duplicate.store ? ` (${preview.duplicate.store})` : ''}. Zapisz go jeszcze raz.
              </span>
            </label>
          )}

          <div className="actions">
            <button className="btn primary" onClick={save} disabled={!canSave}>
              Zapisz zakupy
            </button>
            <button className="btn ghost" onClick={() => setPreview(null)} disabled={busy}>
              Anuluj
            </button>
          </div>
        </div>
      )}

      <h3>Zapisane zakupy</h3>
      {months.length === 0 ? (
        <p className="muted">Nie zapisano jeszcze żadnych zakupów.</p>
      ) : (
        <table>
          <thead>
            <tr>
              <th>Miesiąc</th>
              <th className="num">Wydano</th>
              <th className="num">Zakupy</th>
              <th className="num">Pozycje</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {months.map((month) => (
              <tr key={month.month} className={month.month === open ? 'row-active' : undefined}>
                <td>{monthLabel(month.month)}</td>
                <td className="num">{fmtMoney(month.total)}</td>
                <td className="num">{month.purchases}</td>
                <td className="num">{month.items}</td>
                <td className="num">
                  <button className="btn ghost" onClick={() => setOpen(month.month === open ? null : month.month)}>
                    {month.month === open ? 'Ukryj' : 'Pokaż'}
                  </button>
                  <button className="btn remove" onClick={() => removeMonth(month)}>
                    Usuń
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}

      {selected && (
        <>
          <MonthChart month={selected} />
          {purchases.map((purchase) => (
            <details key={purchase.id} className="expense-purchase">
              <summary>
                <span>{fmtDate(purchase.purchasedOn)}</span>
                <span>{purchase.store ?? 'bez nazwy sklepu'}</span>
                <span className="num">{fmtMoney(purchase.total)}</span>
                <span className="muted small">{purchase.items.length} poz.</span>
                <button
                  className="btn remove small-btn"
                  onClick={(e) => {
                    // a button inside <summary> would also open or close the card
                    e.preventDefault();
                    e.stopPropagation();
                    void remove(purchase);
                  }}
                >
                  Usuń
                </button>
              </summary>
              <div className="table-scroll">
                <table>
                  <thead>
                    <tr>
                      <th>Produkt</th>
                      <th>Kategoria</th>
                      <th className="num">Cena za sztukę</th>
                      <th className="num">Ilość</th>
                      <th className="num">Cena razem</th>
                    </tr>
                  </thead>
                  <tbody>
                    {purchase.items.map((item, index) => (
                      <tr key={index}>
                        <td>{item.name}</td>
                        <td>{item.category}</td>
                        <td className="num">{fmtMoney(item.unitPrice)}</td>
                        <td className="num">{fmtQuantity(item.quantity)}</td>
                        <td className="num">{fmtMoney(item.total)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </details>
          ))}
        </>
      )}
    </section>
  );
}

/** Where the money of one month went, by category: bars, a pie and a table, like the budget chart. */
function MonthChart({ month }: { month: ExpenseMonth }) {
  const { series, ink } = useChartTheme();
  const categories = month.categories;

  const barOption = useMemo(
    () => ({
      animation: false,
      textStyle: { fontFamily: 'Segoe UI, system-ui, sans-serif' },
      grid: { left: 8, right: 24, top: 8, bottom: 8, containLabel: true },
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' }, valueFormatter: (v: number) => money(v) },
      xAxis: { type: 'value', axisLabel: { color: ink.secondary }, splitLine: { lineStyle: { color: ink.grid } } },
      yAxis: {
        type: 'category',
        inverse: true,
        data: categories.map((c) => c.name),
        axisLabel: { color: ink.secondary },
        axisLine: { lineStyle: { color: ink.axis } },
      },
      series: [
        {
          type: 'bar',
          barMaxWidth: 22,
          itemStyle: { color: series[0], borderRadius: [0, 4, 4, 0] },
          data: categories.map((c) => Number(c.total)),
        },
      ],
    }),
    [categories, series, ink],
  );

  const pie = (
    <Chart
      height={300}
      label="Wydatki codzienne według kategorii"
      option={{
        animation: false,
        tooltip: { trigger: 'item', valueFormatter: (v: number) => money(v) },
        legend: { bottom: 0, textStyle: { color: ink.secondary } },
        series: [
          {
            type: 'pie',
            radius: ['38%', '68%'],
            label: { color: ink.primary, formatter: '{b}: {d}%' },
            itemStyle: { borderColor: ink.surface, borderWidth: 2 },
            data: categories.map((c, index) => ({ name: c.name, value: Number(c.total), itemStyle: { color: series[index % series.length] } })),
          },
        ],
      }}
    />
  );

  const total = Number(month.total);
  return (
    <ChartCard
      title={`Na co poszło w ${monthLabel(month.month)}`}
      subtitle={`Razem ${fmtMoney(month.total)} w ${month.purchases} zakupach.`}
      table={{
        headers: ['Kategoria', 'Wydano', 'Udział'],
        rows: categories.map((c) => [c.name, fmtMoney(c.total), total > 0 ? `${((Number(c.total) / total) * 100).toFixed(1).replace('.', ',')}%` : '—']),
      }}
      pie={pie}
    >
      <Chart option={barOption} height={Math.max(160, categories.length * 40 + 40)} label="Wydatki codzienne według kategorii" />
    </ChartCard>
  );
}
