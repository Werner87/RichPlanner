import { useId } from 'react';

/**
 * The RichPlanner mascot: a cheerful guy in sunglasses and a thick gold chain. Pure SVG, animated with
 * CSS (see styles.css, "Mascot"), so it needs no image files. The app icon is drawn from the same shapes.
 */
export default function Mascot({ size = 44 }: { size?: number }) {
  const id = useId().replace(/:/g, '');
  const ref = (name: string) => `${name}-${id}`;
  const url = (name: string) => `url(#${ref(name)})`;
  const star = 'M0 -6 L1.6 -1.6 L6 0 L1.6 1.6 L0 6 L-1.6 1.6 L-6 0 L-1.6 -1.6Z';

  return (
    <svg
      className="mascot"
      width={size}
      height={size}
      viewBox="0 0 120 120"
      role="img"
      aria-label="Maskotka RichPlanner: uśmiechnięty bogacz w okularach i ze złotym łańcuchem"
    >
      <defs>
        <linearGradient id={ref('gold')} x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stopColor="#fff1a8" />
          <stop offset="0.45" stopColor="#f5c542" />
          <stop offset="1" stopColor="#b8860b" />
        </linearGradient>
        <clipPath id={ref('lenses')}>
          <rect x="42" y="36" width="16" height="11" rx="4" />
          <rect x="62" y="36" width="16" height="11" rx="4" />
        </clipPath>
      </defs>

      <g>
        <g className="mascot-body">
          <rect x="53" y="60" width="14" height="20" rx="4" fill="#74462b" />
          <path d="M14 122 Q14 86 42 78 L60 94 L78 78 Q106 86 106 122Z" fill="#27306b" stroke="#8f9cff" strokeWidth="1.2" strokeOpacity="0.7" />
          <path d="M44 77 L60 94 L76 77 L70 73 L50 73Z" fill="#f2efe6" />
          <ellipse cx="60" cy="42" rx="20" ry="23" fill="#8d5a3a" />
          <circle cx="39.5" cy="44" r="3.6" fill="#7c4c30" />
          <circle cx="80.5" cy="44" r="3.6" fill="#7c4c30" />
          <circle cx="39.5" cy="47.6" r="1.7" fill={url('gold')} />
          <circle cx="80.5" cy="47.6" r="1.7" fill={url('gold')} />
          <path d="M39 38 Q38 19 60 18.5 Q82 19 81 38 Q76 27 60 27 Q44 27 39 38Z" fill="#120c09" />
          <path d="M60 44 Q57.5 51 61 51.5" fill="none" stroke="#5a3320" strokeWidth="1.5" strokeLinecap="round" />
          <path d="M51 55 Q60 66 69 55 Q60 58.5 51 55Z" fill="#fff" stroke="#3a190f" strokeWidth="1.6" strokeLinejoin="round" />
          <circle cx="64" cy="58" r="1.5" fill={url('gold')} />
          <rect x="42" y="36" width="16" height="11" rx="4" fill="#0e0e16" />
          <rect x="62" y="36" width="16" height="11" rx="4" fill="#0e0e16" />
          <line x1="58" y1="40" x2="62" y2="40" stroke="#0e0e16" strokeWidth="2" />
          <g clipPath={url('lenses')}>
            <polygon className="mascot-glint" points="0,34 5,34 1,49 -4,49" fill="#fff" opacity="0.7" />
          </g>
          <path d="M45 72 C46 90 54 95 60 95 C66 95 74 90 75 72" fill="none" stroke={url('gold')} strokeWidth="4.2" strokeLinecap="round" />
          <path d="M45 72 C46 90 54 95 60 95 C66 95 74 90 75 72" fill="none" stroke="#8a6508" strokeWidth="4.2" strokeLinecap="round" strokeDasharray="1.6 3.2" opacity="0.55" />
          <g className="mascot-pendant">
            <line x1="60" y1="95" x2="60" y2="97" stroke="#b8860b" strokeWidth="1.6" />
            <circle cx="60" cy="104" r="7.5" fill={url('gold')} stroke="#b8860b" strokeWidth="1" />
            <text x="60" y="108" textAnchor="middle" fontSize="11" fontWeight="700" fontFamily="Segoe UI, Arial, sans-serif" fill="#7a5200">
              $
            </text>
          </g>
        </g>
        <g transform="translate(22 28)">
          <path className="mascot-spark" d={star} fill="#ffe27a" />
        </g>
        <g transform="translate(99 24)">
          <path className="mascot-spark s2" d={star} fill="#ffe27a" />
        </g>
        <g transform="translate(98 72)">
          <path className="mascot-spark s3" d={star} fill="#ffe27a" />
        </g>
        <g transform="translate(23 76)">
          <path className="mascot-spark s4" d={star} fill="#ffe27a" />
        </g>
      </g>
    </svg>
  );
}