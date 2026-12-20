import type { CapitalHistory, PortfolioHistory } from '../api';

/** A point on a time axis: [milliseconds, amount in PLN]. */
export type TimePoint = [number, number];

export type Growth = {
  /** Paid-in capital, known for every day from the cash operations (a step line). */
  capital: TimePoint[];
  /** Net money put into instruments: purchases minus sales, at cost (a step line). */
  invested: TimePoint[];
  /** Portfolio value, known only on the dates of imported reports. */
  value: TimePoint[];
  /** Value minus capital on those same dates, before tax. */
  gain: TimePoint[];
  /** Days with a report for only some of the selected accounts, left out of the combined value. */
  skippedDays: number;
};

const dayStart = (iso: string) => Date.parse(`${iso.slice(0, 10)}T00:00:00Z`);

type Flow = { t: number; capital: number; invested: number };

/**
 * Builds the series for one account or for all of them. Capital and invested come from cash operations;
 * value comes only from report snapshots. Nothing is interpolated: between snapshots there is no value
 * series at all, because the reports hold no prices for those days.
 *
 * For one account, capital includes transfers to or from the user's other accounts. For all accounts
 * together it is external deposits minus withdrawals, so own transfers do not count as paid-in money.
 */
export function buildGrowth(
  scope: 'all' | number,
  capitalHistory: CapitalHistory,
  history: PortfolioHistory,
): Growth {
  const single = scope !== 'all';
  const accounts = capitalHistory.accounts.filter((a) => scope === 'all' || a.accountId === scope);

  const perAccount: Flow[][] = accounts.map((account) =>
    account.points.map((p) => ({
      t: dayStart(p.date),
      capital: Number(p.capital) + (single ? Number(p.transfers) : 0),
      invested: Number(p.invested),
    })),
  );

  const lastBefore = (flows: Flow[], t: number): Flow | undefined => {
    let found: Flow | undefined;
    for (const flow of flows) {
      if (flow.t <= t) {
        found = flow;
      } else {
        break;
      }
    }
    return found;
  };
  const totalAt = (t: number): { capital: number; invested: number } =>
    perAccount.reduce(
      (sum, flows) => {
        const flow = lastBefore(flows, t);
        return { capital: sum.capital + (flow?.capital ?? 0), invested: sum.invested + (flow?.invested ?? 0) };
      },
      { capital: 0, invested: 0 },
    );

  // Value: one point per snapshot day; for several accounts only days on which all of them have one.
  const selectedHistory = history.accounts.filter((a) => scope === 'all' || a.accountId === scope);
  const byDay = new Map<number, Map<number, number>>(); // day -> accountId -> latest value that day
  const latestTime = new Map<string, number>();
  for (const account of selectedHistory) {
    for (const point of account.points) {
      const t = dayStart(point.asOf);
      const key = `${account.accountId}:${t}`;
      const time = Date.parse(point.asOf);
      if ((latestTime.get(key) ?? -Infinity) <= time) {
        latestTime.set(key, time);
        const day = byDay.get(t) ?? new Map<number, number>();
        day.set(account.accountId, Number(point.netWorth));
        byDay.set(t, day);
      }
    }
  }
  const value: TimePoint[] = [];
  let skippedDays = 0;
  for (const [t, values] of [...byDay.entries()].sort((a, b) => a[0] - b[0])) {
    if (values.size === selectedHistory.length) {
      value.push([t, [...values.values()].reduce((sum, v) => sum + v, 0)]);
    } else {
      skippedDays += 1;
    }
  }
  const gain: TimePoint[] = value.map(([t, v]) => [t, v - totalAt(t).capital]);

  // Step lines run on the union of days with operations, extended to the last known date.
  const days = [...new Set(perAccount.flatMap((flows) => flows.map((flow) => flow.t)))].sort((a, b) => a - b);
  const end = Math.max(days.at(-1) ?? 0, value.at(-1)?.[0] ?? 0);
  if (days.length > 0 && end > days[days.length - 1]) {
    days.push(end);
  }
  return {
    capital: days.map((t) => [t, totalAt(t).capital]),
    invested: days.map((t) => [t, totalAt(t).invested]),
    value,
    gain,
    skippedDays,
  };
}