/** Currencies offered in lists. A value outside the list (e.g. from an old import) is still shown. */
export const COMMON_CURRENCIES = ['PLN', 'USD', 'EUR', 'GBP', 'CHF', 'CAD', 'AUD', 'JPY', 'SEK', 'NOK', 'DKK', 'CZK', 'HUF'];

type Props = {
  value: string;
  onChange: (currency: string) => void;
  label: string;
  /** Adds a "choose" entry for a value that is not set yet. */
  allowEmpty?: boolean;
  exclude?: string[];
  className?: string;
};

/** A currency is picked from a list, never typed, so a typo cannot reach the data. */
export default function CurrencySelect({ value, onChange, label, allowEmpty = false, exclude = [], className }: Props) {
  const options = COMMON_CURRENCIES.filter((currency) => !exclude.includes(currency));
  const extra = value !== '' && !options.includes(value) ? [value] : [];
  return (
    <select className={className} aria-label={label} value={value} onChange={(e) => onChange(e.target.value)}>
      {allowEmpty && <option value="">— wybierz —</option>}
      {[...extra, ...options].map((currency) => (
        <option key={currency} value={currency}>
          {currency}
        </option>
      ))}
    </select>
  );
}