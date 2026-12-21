/** "2026-10" as "październik 2026". */
export const monthLabel = (month: string): string => {
  const [year, number] = month.split('-').map(Number);
  return new Date(year, number - 1, 1).toLocaleDateString('pl-PL', { month: 'long', year: 'numeric' });
};