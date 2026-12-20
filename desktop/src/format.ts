// Display formatting only. Values stay exact strings everywhere else.

const money = new Intl.NumberFormat('pl-PL', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const quantity = new Intl.NumberFormat('pl-PL', { maximumFractionDigits: 6 });
const percent = new Intl.NumberFormat('pl-PL', { minimumFractionDigits: 2, maximumFractionDigits: 2 });

export const NONE = '—';

export function fmtMoney(value: string | null | undefined, currency = 'PLN'): string {
  return value == null ? NONE : `${money.format(Number(value))} ${currency}`;
}

export function fmtQuantity(value: string | null | undefined): string {
  return value == null ? NONE : quantity.format(Number(value));
}

/** Takes a fraction (0.1234) and shows a percentage (12,34 %). */
export function fmtPercent(fraction: string | null | undefined): string {
  return fraction == null ? NONE : `${percent.format(Number(fraction) * 100)} %`;
}

export function fmtDate(iso: string | null | undefined): string {
  return iso == null ? NONE : new Date(iso).toLocaleDateString('pl-PL');
}

export function fmtDateTime(iso: string | null | undefined): string {
  return iso == null
    ? NONE
    : new Date(iso).toLocaleString('pl-PL', { dateStyle: 'short', timeStyle: 'short' });
}

/** Sign class for gains and losses, so they are readable in both themes. */
export function signClass(value: string | null | undefined): string {
  if (value == null) {
    return '';
  }
  const number = Number(value);
  return number > 0 ? 'ok' : number < 0 ? 'fail' : '';
}

export function isZero(value: string | null | undefined): boolean {
  return value == null || Number(value) === 0;
}

/** "0.20" (percent typed by the user) to the fraction string the backend stores ("0.002000"). */
export function percentToFraction(percentText: string): string | null {
  const trimmed = percentText.trim().replace(',', '.');
  if (trimmed === '') {
    return null;
  }
  const number = Number(trimmed);
  if (!Number.isFinite(number)) {
    throw new Error('TER musi być liczbą, np. 0,20.');
  }
  return (number / 100).toFixed(6);
}

export function fractionToPercent(fraction: string | null): string {
  return fraction == null ? '' : String(Number((Number(fraction) * 100).toFixed(4)));
}
