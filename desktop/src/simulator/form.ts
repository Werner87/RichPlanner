import type { AccountView, LifeEventKind, SimulationRequest, StartMode, ValueBasis } from '../api';

export const SETTING_KEY = 'simulator.form';

export type TaxMode = 'none' | 'regular' | 'custom';

/** Settings of one account in the simulation. An empty return means "use the general one". */
export type AccountForm = {
  selected: boolean;
  monthly: string;
  taxMode: TaxMode;
  taxCustom: string;
  ret: string;
};

/** One life event as typed: month as YYYY-MM, amount in PLN. An empty account means the only or the typed-in one. */
export type EventForm = {
  id: string;
  month: string;
  kind: LifeEventKind;
  amount: string;
  accountId: string;
};

/** What the user typed. Percentages are written as percent ("7" or "7,5"), money as plain numbers. */
export type FormState = {
  mode: StartMode;
  accounts: Record<string, AccountForm>;
  capital: string;
  costBasis: string;
  startDate: string;
  monthly: string;
  indexation: string;
  ret: string;
  threeScenarios: boolean;
  retLow: string;
  retHigh: string;
  inflation: string;
  fee: string;
  years: string;
  taxMode: TaxMode;
  taxCustom: string;
  goal: string;
  goalBasis: ValueBasis;
  withdrawalRate: string;
  withdrawalAmount: string;
  events: EventForm[];
};

export const REGULAR_TAX_PERCENT = '19';

export const DEFAULT_FORM: FormState = {
  mode: 'PORTFOLIO',
  accounts: {},
  capital: '',
  costBasis: '',
  startDate: '',
  monthly: '0',
  indexation: '0',
  ret: '7',
  threeScenarios: true,
  retLow: '4',
  retHigh: '10',
  inflation: '3',
  fee: '0',
  years: '20',
  taxMode: 'none',
  taxCustom: REGULAR_TAX_PERCENT,
  goal: '',
  goalBasis: 'NET_REAL',
  withdrawalRate: '',
  withdrawalAmount: '',
  events: [],
};

/** A regular account is taxed on gains; an IKE is assumed tax-free for qualifying withdrawals. Both can be changed. */
export function defaultAccountForm(account: AccountView): AccountForm {
  return {
    selected: true,
    monthly: '0',
    taxMode: account.type === 'IKE' ? 'none' : 'regular',
    taxCustom: REGULAR_TAX_PERCENT,
    ret: '',
  };
}

/** Keeps what the user saved for known accounts and adds defaults for new ones. */
export function withAccounts(form: FormState, accounts: AccountView[]): FormState {
  const merged: Record<string, AccountForm> = {};
  for (const account of accounts) {
    merged[String(account.id)] = { ...defaultAccountForm(account), ...(form.accounts?.[String(account.id)] ?? {}) };
  }
  return { ...form, accounts: merged };
}

export function parseForm(stored: string | null): FormState {
  if (!stored) {
    return DEFAULT_FORM;
  }
  try {
    return { ...DEFAULT_FORM, ...(JSON.parse(stored) as Partial<FormState>) };
  } catch {
    return DEFAULT_FORM;
  }
}

function number(text: string, label: string): number {
  const value = Number(text.trim().replace(/\s/g, '').replace(',', '.'));
  if (text.trim() === '' || !Number.isFinite(value)) {
    throw new Error(`${label}: wpisz liczbę.`);
  }
  return value;
}

const optional = (text: string, label: string): number | null => (text.trim() === '' ? null : number(text, label));
const fraction = (percent: number) => (percent / 100).toFixed(6);
const money = (value: number) => value.toFixed(2);

function taxPercentOf(mode: TaxMode, custom: string, label: string): number {
  return mode === 'none' ? 0 : mode === 'regular' ? Number(REGULAR_TAX_PERCENT) : number(custom, label);
}

/** Turns the form into a request, or throws an Error with a message that can be shown as is. */
export function toRequest(form: FormState, accountNames: Record<string, string> = {}): SimulationRequest {
  const years = number(form.years, 'Horyzont');
  const months = Math.round(years * 12);
  if (months < 1 || months > 1200) {
    throw new Error('Horyzont: od 1 miesiąca do 100 lat.');
  }
  const baseReturn = number(form.ret, 'Stopa zwrotu');
  const lowReturn = form.threeScenarios ? number(form.retLow, 'Stopa ostrożna') : null;
  const highReturn = form.threeScenarios ? number(form.retHigh, 'Stopa optymistyczna') : null;

  const manual = form.mode === 'MANUAL';
  const chosen = Object.entries(form.accounts).filter(([, account]) => account.selected);
  if (!manual && chosen.length === 0) {
    throw new Error('Zaznacz co najmniej jedno konto.');
  }
  const accounts = chosen.map(([id, account]) => {
    const name = accountNames[id] ?? `konto ${id}`;
    const own = optional(account.ret, `Stopa zwrotu (${name})`);
    // An own base return keeps the spread of the general scenarios around it.
    return {
      accountId: Number(id),
      monthlyContribution: money(number(account.monthly, `Wpłata miesięczna (${name})`)),
      taxRate: fraction(taxPercentOf(account.taxMode, account.taxCustom, `Podatek (${name})`)),
      annualReturn: own == null ? null : fraction(own),
      conservativeReturn: own == null || lowReturn == null ? null : fraction(own - (baseReturn - lowReturn)),
      optimisticReturn: own == null || highReturn == null ? null : fraction(own + (highReturn - baseReturn)),
    };
  });

  const capital = manual ? number(form.capital, 'Kapitał początkowy') : null;
  const costBasis = manual ? optional(form.costBasis, 'Podstawa kosztowa') : null;
  const goal = optional(form.goal, 'Cel');
  const rate = optional(form.withdrawalRate, 'Stopa wypłaty');
  const oneOff = optional(form.withdrawalAmount, 'Kwota wypłaty');

  return {
    startMode: form.mode,
    accounts: manual ? null : accounts,
    initialCapital: capital == null ? null : money(capital),
    initialCostBasis: costBasis == null ? null : money(costBasis),
    startDate: manual && form.startDate.trim() !== '' ? form.startDate.trim() : null,
    monthlyContribution: manual ? money(number(form.monthly, 'Wpłata miesięczna')) : null,
    annualContributionGrowth: fraction(number(form.indexation, 'Indeksacja wpłat')),
    annualReturn: fraction(baseReturn),
    conservativeReturn: lowReturn == null ? null : fraction(lowReturn),
    optimisticReturn: highReturn == null ? null : fraction(highReturn),
    annualInflation: fraction(number(form.inflation, 'Inflacja')),
    annualFee: fraction(number(form.fee, 'Koszty roczne')),
    horizonMonths: months,
    taxRate: manual ? fraction(taxPercentOf(form.taxMode, form.taxCustom, 'Podatek')) : null,
    goalAmount: goal == null ? null : money(goal),
    goalBasis: goal == null ? null : form.goalBasis,
    withdrawalRate: rate == null ? null : fraction(rate),
    withdrawalAmount: oneOff == null ? null : money(oneOff),
    events: (form.events ?? []).map((event, index) => {
      if (!/^\d{4}-\d{2}$/.test(event.month)) {
        throw new Error(`Wydarzenie ${index + 1}: wybierz miesiąc.`);
      }
      return {
        accountId: manual || event.accountId === '' ? null : Number(event.accountId),
        date: `${event.month}-01`,
        kind: event.kind,
        amount: money(number(event.amount, `Wydarzenie ${index + 1}: kwota`)),
      };
    }),
  };
}

export const BASIS_LABELS: Record<ValueBasis, string> = {
  NOMINAL: 'Nominalna, brutto',
  REAL: 'Realna, brutto',
  NET_NOMINAL: 'Nominalna, po podatku',
  NET_REAL: 'Realna, po podatku',
};

export const BASIS_FIELD = {
  NOMINAL: 'nominalValue',
  REAL: 'realValue',
  NET_NOMINAL: 'netValue',
  NET_REAL: 'netRealValue',
} as const;

export const SCENARIO_LABELS = { CONSERVATIVE: 'Ostrożny', BASE: 'Bazowy', OPTIMISTIC: 'Optymistyczny' } as const;