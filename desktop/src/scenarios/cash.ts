import type { AccountView, Instrument, SimulationRequest } from '../api';
import { fractionToPercent } from '../format';
import { REGULAR_TAX_PERCENT, type TaxMode } from '../simulator/form';

export const CASH_SETTING_KEY = 'scenarios.cash';

/** One way to use the idle money: keep it as cash, or put it into an instrument. */
export type CashOption = {
  key: string;
  label: string;
  /** Expected nominal return in PLN, in percent. For a USD instrument it includes the exchange-rate effect. */
  ret: string;
  fee: string;
  taxMode: TaxMode;
  taxCustom: string;
};

export type CashForm = {
  source: 'ACCOUNT' | 'MANUAL';
  accountId: string;
  amount: string;
  years: string;
  inflation: string;
  /** Return proposed for instruments when options are generated from the portfolio. */
  etfReturn: string;
  options: CashOption[];
};

export const DEFAULT_CASH_FORM: CashForm = {
  source: 'ACCOUNT',
  accountId: '',
  amount: '',
  years: '10',
  inflation: '3',
  etfReturn: '7',
  options: [],
};

const taxFor = (account: AccountView | undefined): TaxMode => (account?.type === 'IKE' ? 'none' : 'regular');

/** Options generated from the real portfolio: keep cash, or buy one of the instruments already held. */
export function generateOptions(
  form: CashForm,
  accounts: AccountView[],
  instruments: Instrument[],
): CashOption[] {
  const account = accounts.find((a) => String(a.id) === form.accountId);
  const taxMode = taxFor(account);
  const held = new Map<string, string>();
  for (const a of accounts) {
    for (const holding of a.holdings) {
      held.set(holding.ticker, holding.name);
    }
  }
  const options: CashOption[] = [
    { key: 'cash', label: 'Trzymam gotówkę', ret: '0', fee: '0', taxMode: 'none', taxCustom: REGULAR_TAX_PERCENT },
  ];
  for (const [ticker, name] of held) {
    const ter = instruments.find((i) => i.ticker === ticker)?.ter ?? null;
    options.push({
      key: `instrument:${ticker}`,
      label: `Kupuję ${ticker} (${name})`,
      ret: form.etfReturn,
      fee: ter == null ? '0' : fractionToPercent(ter),
      taxMode,
      taxCustom: REGULAR_TAX_PERCENT,
    });
  }
  return options;
}

function num(text: string, label: string): number {
  const value = Number(text.trim().replace(/\s/g, '').replace(',', '.'));
  if (text.trim() === '' || !Number.isFinite(value)) {
    throw new Error(`${label}: wpisz liczbę.`);
  }
  return value;
}

const fraction = (percent: number) => (percent / 100).toFixed(6);

/** One simulation per option, all from the same amount, horizon and inflation, so they can be compared. */
export function toRequests(form: CashForm, amount: number): { option: CashOption; request: SimulationRequest }[] {
  if (!(amount >= 0)) {
    throw new Error('Kwota musi być zerem lub większa.');
  }
  const years = num(form.years, 'Horyzont');
  const months = Math.round(years * 12);
  if (months < 1 || months > 1200) {
    throw new Error('Horyzont: od 1 miesiąca do 100 lat.');
  }
  const inflation = fraction(num(form.inflation, 'Inflacja'));
  if (form.options.length === 0) {
    throw new Error('Dodaj co najmniej jedną opcję.');
  }
  return form.options.map((option) => {
    const tax = option.taxMode === 'none' ? 0 : option.taxMode === 'regular' ? Number(REGULAR_TAX_PERCENT) : num(option.taxCustom, `Podatek (${option.label})`);
    return {
      option,
      request: {
        startMode: 'MANUAL' as const,
        accounts: null,
        initialCapital: amount.toFixed(2),
        initialCostBasis: amount.toFixed(2),
        startDate: null,
        monthlyContribution: '0.00',
        annualContributionGrowth: null,
        annualReturn: fraction(num(option.ret, `Stopa zwrotu (${option.label})`)),
        conservativeReturn: null,
        optimisticReturn: null,
        annualInflation: inflation,
        annualFee: fraction(num(option.fee, `Koszty (${option.label})`)),
        horizonMonths: months,
        taxRate: fraction(tax),
        goalAmount: null,
        goalBasis: null,
        withdrawalRate: null,
        withdrawalAmount: null,
      },
    };
  });
}

export function parseCashForm(stored: string | null): CashForm {
  if (!stored) {
    return DEFAULT_CASH_FORM;
  }
  try {
    return { ...DEFAULT_CASH_FORM, ...(JSON.parse(stored) as Partial<CashForm>) };
  } catch {
    return DEFAULT_CASH_FORM;
  }
}