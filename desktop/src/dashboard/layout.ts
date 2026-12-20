export type WidgetId =
  | 'netWorth'
  | 'capital'
  | 'profit'
  | 'cash'
  | 'positions'
  | 'allocation'
  | 'accounts'
  | 'growth'
  | 'history'
  | 'topHoldings'
  | 'freshness';

export type LayoutItem = { id: WidgetId; visible: boolean };

export const SETTING_KEY = 'dashboard.layout';

export const DEFAULT_ORDER: WidgetId[] = [
  'netWorth',
  'capital',
  'profit',
  'cash',
  'positions',
  'allocation',
  'accounts',
  'growth',
  'history',
  'topHoldings',
  'freshness',
];

export const defaultLayout = (): LayoutItem[] => DEFAULT_ORDER.map((id) => ({ id, visible: true }));

/**
 * Turns whatever was stored into a valid layout: unknown or repeated widgets are dropped and widgets
 * added in newer versions of the app are appended visible, so an old saved layout never breaks the page.
 */
export function normalizeLayout(raw: unknown): LayoutItem[] {
  const stored = (raw as { widgets?: unknown })?.widgets;
  const seen = new Set<WidgetId>();
  const result: LayoutItem[] = [];
  if (Array.isArray(stored)) {
    for (const item of stored) {
      const id = (item as LayoutItem)?.id;
      if (DEFAULT_ORDER.includes(id) && !seen.has(id)) {
        seen.add(id);
        result.push({ id, visible: (item as LayoutItem).visible !== false });
      }
    }
  }
  for (const id of DEFAULT_ORDER) {
    if (!seen.has(id)) {
      result.push({ id, visible: true });
    }
  }
  return result;
}

export function parseLayout(json: string | null): LayoutItem[] {
  if (json == null) {
    return defaultLayout();
  }
  try {
    return normalizeLayout(JSON.parse(json));
  } catch {
    return defaultLayout();
  }
}

export const serializeLayout = (layout: LayoutItem[]) => JSON.stringify({ widgets: layout });

export function move(layout: LayoutItem[], index: number, direction: -1 | 1): LayoutItem[] {
  const target = index + direction;
  if (target < 0 || target >= layout.length) {
    return layout;
  }
  const next = [...layout];
  [next[index], next[target]] = [next[target], next[index]];
  return next;
}
/**
 * Moves the widget at {@code index} one place within its own group (e.g. only among the summary tiles),
 * skipping widgets of the other group, so the arrows always change what is visible.
 */
export function moveInGroup(layout: LayoutItem[], index: number, direction: -1 | 1, inGroup: (id: WidgetId) => boolean): LayoutItem[] {
  let target = index + direction;
  while (target >= 0 && target < layout.length && !inGroup(layout[target].id)) {
    target += direction;
  }
  if (target < 0 || target >= layout.length) {
    return layout;
  }
  const next = [...layout];
  [next[index], next[target]] = [next[target], next[index]];
  return next;
}