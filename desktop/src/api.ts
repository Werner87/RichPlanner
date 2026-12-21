// Money and other exact decimals arrive as strings (never floats); format them only for display.

export type Health = { status: string; version: string; javaVersion: string; schemaVersion: number };

export type Issue = { severity: 'ERROR' | 'WARNING'; location: string; message: string };

export type InstrumentChoice = {
  ticker: string;
  name: string;
  currency: string;
  existing: boolean;
  guessed: boolean;
};

export type Preview = {
  previewId: string;
  fileName: string;
  reportLabel: string;
  accountNumber: string | null;
  dateFrom: string | null;
  dateTo: string | null;
  canImport: boolean;
  alreadyImported: boolean;
  accountKnown: boolean;
  newOperations: number;
  duplicateOperations: number;
  closedPositions: number;
  openPositions: number;
  cashTotal: string | null;
  accountType: 'STANDARD' | 'IKE';
  accountName: string;
  instruments: InstrumentChoice[];
  issues: Issue[];
};

export type CommitRequest = {
  previewId: string;
  accountType: string;
  accountName: string;
  instrumentCurrencies: Record<string, string>;
};

export type ImportResult = {
  batchId: number;
  operationsAdded: number;
  operationsSkipped: number;
  lotsUpserted: number;
  snapshotsAdded: number;
  warnings: Issue[];
};

export type HistoryEntry = {
  id: number;
  accountName: string;
  fileName: string;
  reportType: string;
  asOf: string;
  importedAt: string;
  status: 'COMPLETED' | 'FAILED';
  message: string | null;
};

export type Holding = {
  instrumentId: number;
  ticker: string;
  name: string;
  currency: string | null;
  isin: string | null;
  volume: string;
  value: string;
  netProfit: string | null;
  currentPrice: string | null;
  share: string | null;
};

export type Product = { id: number; name: string; defaultCurrency: string };

export type AccountView = {
  id: number;
  xtbNumber: string;
  name: string;
  type: 'STANDARD' | 'IKE';
  asOf: string | null;
  cash: string;
  positionsValue: string;
  netWorth: string;
  deposits: string;
  withdrawals: string;
  transfersNet: string;
  capital: string;
  profit: string;
  profitRatio: string | null;
  products: Product[];
  holdings: Holding[];
};

export type Totals = {
  positionsValue: string;
  cash: string;
  netWorth: string;
  capital: string;
  profit: string;
  profitRatio: string | null;
  transfersImbalance: string;
  oldestAsOf: string | null;
};

export type Portfolio = { totals: Totals; accounts: AccountView[] };

export type DistributionPolicy = 'ACCUMULATING' | 'DISTRIBUTING';
export type Replication = 'PHYSICAL' | 'SYNTHETIC';

export type Instrument = {
  id: number;
  ticker: string;
  name: string;
  category: string | null;
  isin: string | null;
  domicile: string | null;
  currency: string | null;
  distributionPolicy: DistributionPolicy | null;
  replication: Replication | null;
  ter: string | null;
  hasImage: boolean;
  notes: string | null;
};

export type InstrumentDetails = {
  isin: string | null;
  currency: string | null;
  distributionPolicy: DistributionPolicy | null;
  replication: Replication | null;
  ter: string | null;
  notes: string | null;
};

export type ValuationPoint = { asOf: string; positionsValue: string; cash: string; netWorth: string };
export type AccountSeries = { accountId: number; name: string; points: ValuationPoint[] };
export type PortfolioHistory = { accounts: AccountSeries[] };

export type CapitalPoint = { date: string; capital: string; transfers: string; invested: string };
export type AccountCapital = { accountId: number; name: string; points: CapitalPoint[] };
export type CapitalHistory = { accounts: AccountCapital[] };

type BackendInfo = { baseUrl: string; token: string };

let cached: Promise<BackendInfo> | null = null;

function backendInfo(): Promise<BackendInfo> {
  cached ??= window.richplanner.getBackendInfo();
  return cached;
}

async function request(method: string, path: string, body?: unknown): Promise<Response> {
  const { baseUrl, token } = await backendInfo();
  const headers: Record<string, string> = { 'X-RichPlanner-Token': token };
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  let response: Response;
  try {
    response = await fetch(`${baseUrl}${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw new Error('Brak połączenia z backendem.');
  }
  if (!response.ok) {
    let message = `Błąd serwera (HTTP ${response.status}).`;
    try {
      const payload = (await response.json()) as { error?: string };
      if (payload.error) {
        message = payload.error;
      }
    } catch {
      // keep the generic message
    }
    throw new Error(message);
  }
  return response;
}

async function send<T>(method: string, path: string, body?: unknown): Promise<T> {
  const response = await request(method, path, body);
  return response.status === 204 ? (undefined as T) : ((await response.json()) as T);
}

export const apiGet = <T>(path: string) => send<T>('GET', path);

export const fetchHealth = () => apiGet<Health>('/api/health');
export const fetchPortfolio = () => apiGet<Portfolio>('/api/portfolio');
export const fetchHistory = () => apiGet<HistoryEntry[]>('/api/imports');
export const fetchInstruments = () => apiGet<Instrument[]>('/api/instruments');

export const previewReport = (path: string) => send<Preview[]>('POST', '/api/imports/preview', { path });
export const commitImport = (body: CommitRequest) => send<ImportResult>('POST', '/api/imports/commit', body);

export const saveInstrument = (id: number, details: InstrumentDetails) =>
  send<Instrument>('PUT', `/api/instruments/${id}`, details);
export const setInstrumentImage = (id: number, path: string) =>
  send<Instrument>('PUT', `/api/instruments/${id}/image`, { path });
export const clearInstrumentImage = (id: number) => send<void>('DELETE', `/api/instruments/${id}/image`);

/** The picture as an object URL (the token header rules out a plain <img src>). Revoke it when done. */
export async function fetchInstrumentImageUrl(id: number): Promise<string> {
  const response = await request('GET', `/api/instruments/${id}/image`);
  return URL.createObjectURL(await response.blob());
}

export const fetchValuationHistory = () => apiGet<PortfolioHistory>('/api/portfolio/history');

export async function fetchSetting(key: string): Promise<string | null> {
  return (await apiGet<{ value: string | null }>(`/api/settings/${key}`)).value;
}

export const saveSetting = (key: string, value: string) => send<unknown>('PUT', `/api/settings/${key}`, { value });
export const fetchCapitalHistory = () => apiGet<CapitalHistory>('/api/portfolio/capital-history');

export type StartMode = 'PORTFOLIO' | 'MANUAL';
export type ValueBasis = 'NOMINAL' | 'REAL' | 'NET_NOMINAL' | 'NET_REAL';

/** Rates are fractions as strings ("0.07" = 7%). Null means "not set". */
export type AccountSettings = {
  accountId: number;
  monthlyContribution: string;
  taxRate: string;
  annualReturn: string | null;
  conservativeReturn: string | null;
  optimisticReturn: string | null;
};

export type SimulationRequest = {
  startMode: StartMode;
  accounts: AccountSettings[] | null;
  initialCapital: string | null;
  initialCostBasis: string | null;
  startDate: string | null;
  monthlyContribution: string | null;
  annualContributionGrowth: string | null;
  annualReturn: string;
  conservativeReturn: string | null;
  optimisticReturn: string | null;
  annualInflation: string;
  annualFee: string | null;
  horizonMonths: number;
  taxRate: string | null;
  goalAmount: string | null;
  goalBasis: ValueBasis | null;
  withdrawalRate: string | null;
  withdrawalAmount: string | null;
  events?: EventRequest[] | null;
};

export type LifeEventKind = 'DEPOSIT' | 'WITHDRAWAL' | 'CONTRIBUTION_CHANGE';

/** A date (only the month counts) and what happens: money in, money out, or a new monthly contribution. */
export type EventRequest = { accountId: number | null; date: string; kind: LifeEventKind; amount: string };

export type SimPoint = {
  month: number;
  date: string;
  contribution: string;
  cumulativeContributions: string;
  totalInvested: string;
  nominalValue: string;
  realValue: string;
  growth: string;
  costBasis: string;
  taxIfLiquidated: string;
  netValue: string;
  netRealValue: string;
};

export type SimIncome = {
  annualGross: string;
  annualTax: string;
  annualNet: string;
  monthlyGross: string;
  monthlyTax: string;
  monthlyNet: string;
};
export type SimWithdrawal = { gross: string; tax: string; net: string };

export type SimPart = {
  accountId: number | null;
  name: string;
  annualReturn: string;
  points: SimPoint[];
  income: SimIncome | null;
  withdrawal: SimWithdrawal | null;
};

export type SimScenario = {
  name: 'CONSERVATIVE' | 'BASE' | 'OPTIMISTIC';
  /** Null when accounts use different returns. */
  annualReturn: string | null;
  /** The sum of all parts. */
  points: SimPoint[];
  goal: { amount: string; basis: ValueBasis; month: number | null; date: string | null } | null;
  income: SimIncome | null;
  withdrawal: SimWithdrawal | null;
  parts: SimPart[];
};

export type SimStartPart = {
  accountId: number | null;
  name: string;
  initialCapital: string;
  initialCostBasis: string;
  monthlyContribution: string;
  taxRate: string;
};

export type SimulationResponse = {
  start: { mode: StartMode; startDate: string; initialCapital: string; initialCostBasis: string; parts: SimStartPart[] };
  scenarios: SimScenario[];
  sensitivity: { label: string; baseFinal: string; variantFinal: string; difference: string }[];
  notes: string[];
};

export const runSimulation = (body: SimulationRequest) => send<SimulationResponse>('POST', '/api/simulations/run', body);

export type ScenarioView = {
  id: number;
  name: string;
  description: string;
  startMode: StartMode;
  startDate: string;
  createdAt: string;
  updatedAt: string;
  request: SimulationRequest;
  /** What the user typed in the Simulator, so the scenario can be reopened exactly as it was. */
  form: unknown;
};

export type ScenarioBody = { name: string; description: string; request: SimulationRequest | null; form: unknown };

export const fetchScenarios = () => apiGet<ScenarioView[]>('/api/scenarios');
export const createScenario = (body: ScenarioBody) => send<ScenarioView>('POST', '/api/scenarios', body);
export const updateScenario = (id: number, body: ScenarioBody) => send<ScenarioView>('PUT', `/api/scenarios/${id}`, body);
export const copyScenario = (id: number, name: string) => send<ScenarioView>('POST', `/api/scenarios/${id}/copy`, { name });
export const deleteScenario = (id: number) => send<void>('DELETE', `/api/scenarios/${id}`);
export const runScenario = (id: number) => send<SimulationResponse>('POST', `/api/scenarios/${id}/run`);

// ---- Historical prices (downloaded on request, or loaded from a file) ----

export type PriceSource = 'YAHOO' | 'CSV';

export type PriceSeries = {
  id: number;
  kind: 'PRICE' | 'FX';
  instrumentId: number | null;
  currency: string;
  quoteCurrency: string | null;
  source: PriceSource;
  symbol: string;
  fetchedAt: string;
  from: string | null;
  to: string | null;
  count: number;
};

export type MarketInstrument = {
  id: number;
  ticker: string;
  name: string;
  currency: string | null;
  /** The symbol that last worked, else a guess from the XTB ticker. */
  suggestedSymbol: string;
  remembered: boolean;
};

export type SymbolCandidate = { symbol: string; name: string; exchange: string; type: string };

export type NetworkStatus = { state: 'OPEN' | 'CLOSED'; lastUsedAt: string | null; lastPurpose: string | null };

export type MarketOverview = { network: NetworkStatus; instruments: MarketInstrument[]; series: PriceSeries[] };

export type SeriesInfo = { symbol: string; source: PriceSource; currency: string; from: string; to: string; count: number };

export type BacktestPoint = {
  date: string;
  invested: string;
  value: string;
  gain: string;
  tax: string;
  netValue: string;
  netRealValue: string;
};

export type BacktestResult = {
  firstDate: string;
  lastDate: string;
  points: BacktestPoint[];
  totalInvested: string;
  finalValue: string;
  gain: string;
  tax: string;
  netValue: string;
  netRealValue: string;
  annualizedReturn: string | null;
  notes: string[];
};

export type BacktestResponse = {
  instrument: string;
  price: SeriesInfo;
  fx: SeriesInfo | null;
  result: BacktestResult;
  notes: string[];
};

export type BacktestRequest = {
  instrumentId: number;
  from: string | null;
  to: string | null;
  initialAmount: string;
  monthlyContribution: string;
  taxRate: string;
  annualInflation: string;
};

export type HistoryWindow = { years: number; cagr: string | null };

export type HistoryStats = {
  from: string;
  to: string;
  years: string;
  observations: number;
  cagr: string | null;
  volatility: string | null;
  maxDrawdown: string;
  windows: HistoryWindow[];
};

export type StatsResponse = {
  instrument: string;
  price: SeriesInfo;
  fx: SeriesInfo | null;
  inZloty: HistoryStats;
  inOwnCurrency: HistoryStats;
  notes: string[];
};

export const fetchMarket = () => apiGet<MarketOverview>('/api/market');
export const downloadPrices = (instrumentId: number, symbol: string) =>
  send<PriceSeries>('POST', '/api/market/download', { instrumentId, source: 'YAHOO', symbol });
export const downloadFx = (currency: string) => send<PriceSeries>('POST', '/api/market/fx/download', { currency });
export const importPriceCsv = (instrumentId: number | null, currency: string, path: string) =>
  send<PriceSeries>('POST', '/api/market/csv', { instrumentId, currency, path });
export const deletePriceSeries = (id: number) => send<void>('DELETE', `/api/market/series/${id}`);
export const runBacktest = (body: BacktestRequest) => send<BacktestResponse>('POST', '/api/market/backtest', body);
export const fetchHistoryStats = (instrumentId: number) => apiGet<StatsResponse>(`/api/market/stats/${instrumentId}`);export const searchSymbols = (query: string) => send<SymbolCandidate[]>('POST', '/api/market/search', { query });
export type BackupInfo = { createdAt: string; appVersion: string; schemaVersion: number; images: number; databaseBytes: number };
export type RestoreResult = { backup: BackupInfo; restartRequired: boolean };

export const createBackup = (path: string) => send<BackupInfo>('POST', '/api/backup/create', { path });
export const inspectBackup = (path: string) => send<BackupInfo>('POST', '/api/backup/inspect', { path });
export const restoreBackup = (path: string) => send<RestoreResult>('POST', '/api/backup/restore', { path });

export type ClearScope = 'PORTFOLIO' | 'MARKET' | 'SCENARIOS' | 'EXPENSES' | 'EVERYTHING';
export type ClearResult = { cleared: ClearScope[]; removed: Record<string, number>; safetyCopy: string | null };

/** Clears the named kinds of data. With keepSafetyCopy the backend first writes a backup it can be restored from. */
export const clearData = (scopes: ClearScope[], keepSafetyCopy: boolean) =>
  send<ClearResult>('POST', '/api/data/clear', { scopes, keepSafetyCopy });

// ---- Financial independence ----

export type FiRequest = {
  startMode: StartMode;
  capital: string | null;
  monthlyExpenses: string | null;
  withdrawalRate: string | null;
  taxRate: string | null;
  gainShare: string | null;
  monthlyContribution: string | null;
  contributionGrowth: string | null;
  annualReturn: string | null;
  annualInflation: string | null;
  annualFee: string | null;
  horizonYears: number | null;
  currentAge: number | null;
  targetYears: number | null;
  leanShare: string | null;
  fatShare: string | null;
};

export type FiVariant = {
  name: 'LEAN' | 'STANDARD' | 'FAT';
  monthlyExpenses: string;
  fiNumber: string;
  annualGross: string;
  annualTax: string;
  annualNet: string;
  progress: string;
  missing: string;
  reached: boolean;
  months: number | null;
  date: string | null;
  years: string | null;
  ageAtFi: number | null;
  coastNumber: string | null;
  coastReached: boolean | null;
};

export type FiTarget = {
  years: number;
  achievable: boolean;
  requiredMonthly: string | null;
  currentMonthly: string;
  extraMonthly: string | null;
};

export type FiLever = { label: string; months: number | null; deltaMonths: number | null };

export type FiResponse = {
  start: { mode: StartMode; startDate: string; capital: string };
  variants: FiVariant[];
  target: FiTarget | null;
  levers: FiLever[];
  path: { month: number; date: string; realValue: string; nominalValue: string }[];
  notes: string[];
};

export const runFi = (body: FiRequest) => send<FiResponse>('POST', '/api/fi/run', body);
// ---- Plan versus actual ----

export type PlanVsActualRequest = {
  accountId: number | null;
  baselineDate: string | null;
  monthlyContribution: string | null;
  contributionGrowth: string | null;
  annualReturn: string | null;
  annualFee: string | null;
};

export type PlanComparison = {
  date: string;
  monthsSinceBaseline: number;
  actual: string;
  planned: string;
  difference: string;
  differenceRatio: string | null;
  monthsAhead: number | null;
  actualContributions: string;
  plannedContributions: string;
  marketEffect: string;
};

export type PlanVsActualResponse = {
  baseline: { date: string; value: string };
  points: PlanComparison[];
  latest: PlanComparison;
  availableBaselines: string[];
  notes: string[];
};

export const runPlanVsActual = (body: PlanVsActualRequest) => send<PlanVsActualResponse>('POST', '/api/plan-vs-actual/run', body);
// ---- Budget ----

export type BudgetFrequency = 'MONTHLY' | 'YEARLY';
export type BudgetLine = { name: string; category: string | null; amount: string; frequency: BudgetFrequency };
export type BudgetRequest = { incomes: BudgetLine[]; expenses: BudgetLine[] };

export type BudgetSummary = {
  monthlyIncome: string;
  monthlyExpenses: string;
  monthlySurplus: string;
  savingsRate: string | null;
  annualIncome: string;
  annualExpenses: string;
  annualSurplus: string;
  categories: { name: string; monthly: string; share: string }[];
};

export const runBudget = (body: BudgetRequest) => send<BudgetSummary>('POST', '/api/budget/summary', body);

// ---- Everyday expenses (CSV receipts) ----

export type ExpenseItem = { line: number; name: string; unitPrice: string; quantity: string; total: string };

export type ExpensePreview = {
  fileName: string;
  encoding: string;
  items: ExpenseItem[];
  warnings: string[];
  errors: string[];
  total: string;
  /** Set when a file with exactly this content was stored before. */
  duplicate: { purchaseId: number; purchasedOn: string; store: string | null } | null;
  /** Guessed from the file name; null when the name says nothing usable. */
  suggestedDate: string | null;
  suggestedStore: string | null;
};

export type ExpenseImport = { path: string; date: string; store: string; category: string; confirmDuplicate: boolean };
export type ExpenseStored = { purchaseId: number; purchasedOn: string; store: string | null; items: number; total: string };

export type ExpenseMonth = {
  month: string;
  total: string;
  purchases: number;
  items: number;
  categories: { name: string; total: string }[];
};

export type ExpensePurchase = {
  id: number;
  purchasedOn: string;
  store: string | null;
  fileName: string | null;
  total: string;
  items: { name: string; category: string; unitPrice: string; quantity: string; total: string }[];
};

export const previewExpenses = (path: string) => send<ExpensePreview>('POST', '/api/expenses/preview', { path });
export const importExpenses = (body: ExpenseImport) => send<ExpenseStored>('POST', '/api/expenses/import', body);
export const fetchExpenseMonths = () => send<ExpenseMonth[]>('GET', '/api/expenses/months');
export const fetchExpenseMonth = (month: string) => send<ExpensePurchase[]>('POST', '/api/expenses/month', { month });
export const deleteExpensePurchase = (id: number) => send<void>('DELETE', `/api/expenses/purchases/${id}`);
export type ExpensePeriod = 'THIS_MONTH' | 'LAST_2' | 'LAST_3' | 'LAST_6' | 'LAST_12' | 'ALL' | 'CUSTOM';

/** Average monthly everyday spending over a window of calendar months; months without purchases count as zero. */
export type ExpenseAverage = {
  months: number;
  from: string | null;
  to: string | null;
  monthlyTotal: string;
  categories: { name: string; total: string }[];
};

/** \months\ is read only with the CUSTOM period (1 to 120). */
export const fetchExpenseAverage = (period: ExpensePeriod, months?: number) =>
  send<ExpenseAverage>('POST', '/api/expenses/average', period === 'CUSTOM' ? { period, months } : { period });
export const deleteExpenseMonth = (month: string) => send<void>('DELETE', `/api/expenses/months/${month}`);
export type AccountRemoval = { name: string; removed: Record<string, number>; safetyCopy: string | null };

/** Removes the account with everything imported for it. A safety copy is written first unless told otherwise. */
export const deleteAccount = (id: number) => send<AccountRemoval>('DELETE', `/api/accounts/${id}`);
