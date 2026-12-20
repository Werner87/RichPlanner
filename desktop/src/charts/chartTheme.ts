import { useTheme } from '../theme';

// Categorical slots in fixed order, validated for both surfaces (colour-blind safe, adjacent pairs).
// Colour follows the entity, never its rank, so callers pick a slot from a stable key.
const SERIES = {
  light: ['#257de0', '#f47230', '#00b894', '#f2a600', '#ee7fac', '#008a17', '#6a4ce2', '#ec4647'],
  dark: ['#338ced', '#e76624', '#00a888', '#d28e05', '#e24d8b', '#0aac23', '#9887ef', '#eb6263'],
};

const INK = {
  light: { primary: '#191919', secondary: '#666666', grid: '#e7e7e7', axis: '#c2c2c2', surface: '#ffffff', neutral: '#b4b4b4' },
  dark: { primary: '#efefef', secondary: '#9c9c9c', grid: '#303030', axis: '#474747', surface: '#161a21', neutral: '#5b6270' },
};

export const SERIES_COUNT = SERIES.light.length;

export function useChartTheme() {
  const theme = useTheme();
  return { series: SERIES[theme], ink: INK[theme] };
}