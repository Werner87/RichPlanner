// Pure helpers for time-axis charts: the period buttons (1M, 3M, ...) and fitting the value axis to the
// visible part. Kept free of React and ECharts so they can be checked on their own.

export type Point = [number, number];
/** A visible time window, in milliseconds since the epoch. */
export type Win = { start: number; end: number };
/**
 * Where a period is measured from: 'end' counts back from the newest point (history), 'start' counts
 * forward from the first point (forecasts, which begin today and run into the future).
 */
export type Anchor = 'end' | 'start';
export type PeriodKey = '1M' | '3M' | '6M' | 'YTD' | '1R' | '3L' | '5L' | '10L' | '20L' | 'MAX';

export const PERIODS: { key: PeriodKey; label: string; title: string; months?: number }[] = [
  { key: '1M', label: '1M', title: '1 miesiąc', months: 1 },
  { key: '3M', label: '3M', title: '3 miesiące', months: 3 },
  { key: '6M', label: '6M', title: '6 miesięcy', months: 6 },
  { key: 'YTD', label: 'YTD', title: 'Od początku roku' },
  { key: '1R', label: '1R', title: '1 rok', months: 12 },
  { key: '3L', label: '3L', title: '3 lata', months: 36 },
  { key: '5L', label: '5L', title: '5 lat', months: 60 },
  { key: '10L', label: '10L', title: '10 lat', months: 120 },
  { key: '20L', label: '20L', title: '20 lat', months: 240 },
  { key: 'MAX', label: 'Max', title: 'Cały zakres danych' },
];

/** Any ECharts option; only xAxis and series are looked at. */
type OptionLike = object;

type Parts = { xAxis?: unknown; series?: unknown };

function isPoint(value: unknown): value is Point {
  return Array.isArray(value) && typeof value[0] === 'number' && typeof value[1] === 'number' && Number.isFinite(value[1]);
}

/** The [time, value] points of every series that has them. */
export function seriesPoints(option: OptionLike): Point[][] {
  const parts = option as Parts;
  const series = Array.isArray(parts.series) ? parts.series : [];
  const result: Point[][] = [];
  for (const entry of series as { data?: unknown }[]) {
    if (entry && Array.isArray(entry.data)) {
      const points = entry.data.filter(isPoint);
      if (points.length > 0) {
        result.push(points);
      }
    }
  }
  return result;
}

function hasTimeAxis(option: OptionLike): boolean {
  const parts = option as Parts;
  const axis = Array.isArray(parts.xAxis) ? parts.xAxis[0] : parts.xAxis;
  return typeof axis === 'object' && axis !== null && (axis as { type?: string }).type === 'time';
}

/** First and last time of the data, or null when this is not a time chart or has no span to zoom into. */
export function timeBounds(option: OptionLike): Win | null {
  if (!hasTimeAxis(option)) {
    return null;
  }
  let start = Infinity;
  let end = -Infinity;
  for (const points of seriesPoints(option)) {
    for (const [t] of points) {
      start = Math.min(start, t);
      end = Math.max(end, t);
    }
  }
  return end > start ? { start, end } : null;
}

function addMonths(time: number, months: number): number {
  const date = new Date(time);
  date.setUTCMonth(date.getUTCMonth() + months);
  return date.getTime();
}

/** The window for a period, or null for the whole range (also when the period is not shorter than the data). */
export function windowFor(key: PeriodKey, bounds: Win, anchor: Anchor): Win | null {
  if (key === 'MAX') {
    return null;
  }
  const period = PERIODS.find((p) => p.key === key);
  if (!period) {
    return null;
  }
  let start: number;
  let end: number;
  if (key === 'YTD') {
    if (anchor !== 'end') {
      return null;
    }
    end = bounds.end;
    start = Date.UTC(new Date(end).getUTCFullYear(), 0, 1);
  } else if (anchor === 'end') {
    end = bounds.end;
    start = addMonths(end, -(period.months ?? 0));
  } else {
    start = bounds.start;
    end = addMonths(start, period.months ?? 0);
  }
  const narrower = anchor === 'end' ? start > bounds.start : end < bounds.end;
  if (!narrower) {
    return null;
  }
  // A little air on both sides so points on the edge are not cut in half.
  const margin = (end - start) * 0.015;
  return { start: start - margin, end: end + margin };
}

/** Only periods that actually narrow the view are offered, plus Max. */
export function availablePeriods(bounds: Win, anchor: Anchor): PeriodKey[] {
  return PERIODS.filter((p) => p.key === 'MAX' || windowFor(p.key, bounds, anchor) !== null).map((p) => p.key);
}

export type View = { key: PeriodKey | 'custom'; custom?: Win };

/** The window a stored view means for the current data (null = everything). */
export function resolveView(view: View, bounds: Win, anchor: Anchor): Win | null {
  if (view.key === 'MAX') {
    return null;
  }
  if (view.key === 'custom') {
    const w = view.custom;
    if (!w || w.end <= bounds.start || w.start >= bounds.end) {
      return null;
    }
    return w.start <= bounds.start && w.end >= bounds.end ? null : w;
  }
  return windowFor(view.key, bounds, anchor);
}

/**
 * Value-axis range that fits what is visible in the window: the points inside it, and the nearest
 * point on each side (the line passes through the window between them). Null when nothing qualifies.
 */
export function fitY(series: Point[][], start: number, end: number): { min: number; max: number } | null {
  let low = Infinity;
  let high = -Infinity;
  for (const points of series) {
    let before: Point | undefined;
    let after: Point | undefined;
    for (const point of points) {
      const [t, v] = point;
      if (t >= start && t <= end) {
        low = Math.min(low, v);
        high = Math.max(high, v);
      } else if (t < start && (!before || t > before[0])) {
        before = point;
      } else if (t > end && (!after || t < after[0])) {
        after = point;
      }
    }
    for (const edge of [before, after]) {
      if (edge) {
        low = Math.min(low, edge[1]);
        high = Math.max(high, edge[1]);
      }
    }
  }
  if (!Number.isFinite(low) || !Number.isFinite(high)) {
    return null;
  }
  const span = high - low;
  const pad = span > 0 ? span * 0.08 : Math.max(Math.abs(high) * 0.05, 1);
  return { min: low - pad, max: high + pad };
}
