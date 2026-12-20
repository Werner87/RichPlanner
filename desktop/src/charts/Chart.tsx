import { BarChart, LineChart, PieChart } from 'echarts/charts';
import { DataZoomInsideComponent, GridComponent, LegendComponent, TooltipComponent } from 'echarts/components';
import * as echarts from 'echarts/core';
import { SVGRenderer } from 'echarts/renderers';
import { useEffect, useMemo, useRef, useState } from 'react';
import {
  PERIODS,
  availablePeriods,
  fitY,
  resolveView,
  seriesPoints,
  timeBounds,
  windowFor,
  type Anchor,
  type PeriodKey,
  type View,
  type Win,
} from './timeRange';

echarts.use([BarChart, LineChart, PieChart, GridComponent, LegendComponent, TooltipComponent, DataZoomInsideComponent, SVGRenderer]);

type Props = {
  option: echarts.EChartsCoreOption;
  height?: number;
  label: string;
  /** Time charts only: measure the period buttons from the newest point (default) or from the first one. */
  anchor?: Anchor;
};

function sameWindow(a: Win | null, b: Win | null): boolean {
  if (a === null || b === null) {
    return a === b;
  }
  return Math.abs(a.start - b.start) < 1000 && Math.abs(a.end - b.end) < 1000;
}

type AxisOption ={ min?: number | string; max?: number | string } & Record<string, unknown>;

/** The value-axis limits to use for a window: fitted to what is visible, or the chart's own when everything shows. */
function yAxisFor(option: echarts.EChartsCoreOption, win: Win | null): { min: unknown; max: unknown } | null {
  const axis = (option as { yAxis?: unknown }).yAxis;
  if (!axis || Array.isArray(axis)) {
    return null;
  }
  const own = axis as AxisOption;
  const fit = win ? fitY(seriesPoints(option), win.start, win.end) : null;
  return fit ? { min: fit.min, max: fit.max } : { min: own.min ?? null, max: own.max ?? null };
}

/**
 * Thin wrapper: one ECharts instance per component, resized with its container, disposed on unmount.
 * A chart with a time axis also gets period buttons (1M, 3M, ...), drag to pan and Ctrl + wheel to zoom;
 * the value axis follows the visible part.
 */
export default function Chart({ option, height = 260, label, anchor = 'end' }: Props) {
  const element = useRef<HTMLDivElement>(null);
  const chart = useRef<echarts.ECharts | null>(null);
  const view = useRef<View>({ key: 'MAX' });
  const latest = useRef({ option, anchor });
  latest.current = { option, anchor };
  const [active, setActive] = useState<View['key']>('MAX');

  const bounds = useMemo(() => timeBounds(option), [option]);
  const periods = useMemo(() => (bounds ? availablePeriods(bounds, anchor) : []), [bounds, anchor]);

  useEffect(() => {
    if (!element.current) {
      return;
    }
    const instance = echarts.init(element.current, undefined, { renderer: 'svg' });
    chart.current = instance;
    const observer = new ResizeObserver(() => instance.resize());
    observer.observe(element.current);

    // Zoom or pan by hand (or by a period button): remember the window and fit the value axis to it.
    const onZoom = () => {
      const { option: current, anchor: currentAnchor } = latest.current;
      const range = timeBounds(current);
      if (!range) {
        return;
      }
      const zoom = (instance.getOption() as { dataZoom?: { startValue?: unknown; endValue?: unknown }[] }).dataZoom?.[0];
      const start = Number(zoom?.startValue);
      const end = Number(zoom?.endValue);
      if (!Number.isFinite(start) || !Number.isFinite(end)) {
        return;
      }
      const full = start <= range.start + 1 && end >= range.end - 1;
      const win: Win | null = full ? null : { start, end };
      // A period button already stored its own view; anything else is the user dragging or zooming.
      const expected = view.current.key === 'custom' ? undefined : resolveView(view.current, range, currentAnchor);
      if (expected === undefined || !sameWindow(win, expected)) {
        view.current = full ? { key: 'MAX' } : { key: 'custom', custom: win ?? undefined };
        setActive(view.current.key);
      }
      const y = yAxisFor(current, win);
      if (y) {
        instance.setOption({ yAxis: y });
      }
    };
    instance.on('datazoom', onZoom);

    // While Ctrl is held a drag moves the module the chart sits in, so the chart must not pan at the same time.
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Control' && timeBounds(latest.current.option)) {
        instance.setOption({ dataZoom: [{ moveOnMouseMove: event.type === 'keyup' }] });
      }
    };
    const onBlur = () => {
      if (timeBounds(latest.current.option)) {
        instance.setOption({ dataZoom: [{ moveOnMouseMove: true }] });
      }
    };
    window.addEventListener('keydown', onKey);
    window.addEventListener('keyup', onKey);
    window.addEventListener('blur', onBlur);

    return () => {
      window.removeEventListener('keydown', onKey);
      window.removeEventListener('keyup', onKey);
      window.removeEventListener('blur', onBlur);
      observer.disconnect();
      instance.dispose();
      chart.current = null;
    };
  }, []);

  useEffect(() => {
    const calm = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    const range = timeBounds(option);
    const win = range ? resolveView(view.current, range, anchor) : null;
    const y = range ? yAxisFor(option, win) : null;
    const base = option as { yAxis?: Record<string, unknown> };
    chart.current?.setOption(
      {
        ...option,
        ...(range && y && base.yAxis ? { yAxis: { ...base.yAxis, ...y } } : {}),
        ...(range
          ? {
              dataZoom: [
                {
                  type: 'inside',
                  xAxisIndex: 0,
                  filterMode: 'none',
                  zoomOnMouseWheel: 'ctrl',
                  moveOnMouseMove: true,
                  moveOnMouseWheel: false,
                  ...(win ? { startValue: win.start, endValue: win.end } : { start: 0, end: 100 }),
                },
              ],
            }
          : {}),
        animation: !calm,
        animationDuration: 700,
        animationEasing: 'cubicOut',
        animationDurationUpdate: 400,
      },
      true,
    );
    if (!range) {
      view.current = { key: 'MAX' };
    }
    setActive(win ? view.current.key : 'MAX');
  }, [option, anchor]);

  function pick(key: PeriodKey) {
    const instance = chart.current;
    if (!instance || !bounds) {
      return;
    }
    view.current = { key };
    setActive(key);
    const win = windowFor(key, bounds, anchor);
    instance.dispatchAction(
      win ? { type: 'dataZoom', startValue: win.start, endValue: win.end } : { type: 'dataZoom', start: 0, end: 100 },
    );
    const y = yAxisFor(option, win);
    if (y) {
      instance.setOption({ yAxis: y });
    }
  }

  return (
    <div className="chart-wrap">
      {bounds && periods.length > 1 && (
        <div className="range-bar">
          <div className="seg range-seg" role="group" aria-label="Zakres czasu na wykresie">
            {periods.map((key) => {
              const period = PERIODS.find((p) => p.key === key)!;
              return (
                <button
                  key={key}
                  className={key === active ? 'seg-item active' : 'seg-item'}
                  aria-pressed={key === active}
                  title={period.title}
                  onClick={() => pick(key)}
                >
                  {period.label}
                </button>
              );
            })}
          </div>
          <span className="range-hint">Przeciągnij, aby przesunąć · Ctrl + kółko myszy przybliża</span>
        </div>
      )}
      <div ref={element} style={{ height }} role="img" aria-label={label} />
    </div>
  );
}
