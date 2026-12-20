import Help from '../help/Help';
import type { TermKey } from '../help/glossary';

type Props = { label: string; value: string; sub?: string; tone?: string; help?: TermKey };

/** A single headline number. Not a chart, so it needs no plot, axis or legend. */
export default function Tile({ label, value, sub, tone, help }: Props) {
  return (
    <div className="tile">
      <div className="tile-label">
        {label}
        {help && <Help term={help} />}
      </div>
      <div className={`tile-value ${tone ?? ''}`}>{value}</div>
      {sub && <div className={`tile-sub ${tone ?? ''}`}>{sub}</div>}
    </div>
  );
}