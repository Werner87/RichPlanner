import { useId, useRef, useState, type ReactNode } from 'react';
import { GLOSSARY, type TermKey } from './glossary';

type Props = { term: TermKey; children?: ReactNode };

const WIDTH = 300;

/**
 * An explanation shown on hover or keyboard focus. Without children it is a small "?" next to a label;
 * with children it underlines the word it explains.
 */
export default function Help({ term, children }: Props) {
  const entry = GLOSSARY[term];
  const [position, setPosition] = useState<{ left: number; top: number } | null>(null);
  const anchor = useRef<HTMLSpanElement>(null);
  const id = useId();

  const show = () => {
    const rect = anchor.current?.getBoundingClientRect();
    if (!rect) {
      return;
    }
    const left = Math.max(8, Math.min(rect.left, window.innerWidth - WIDTH - 8));
    const below = rect.bottom + 6;
    // Flip above when there is no room underneath.
    const top = below + 160 > window.innerHeight ? Math.max(8, rect.top - 6 - 150) : below;
    setPosition({ left, top });
  };
  const hide = () => setPosition(null);

  return (
    <>
      <span
        ref={anchor}
        className={children ? 'help-term' : 'help-icon'}
        role="button"
        tabIndex={0}
        aria-label={`Wyjaśnienie: ${entry.title}`}
        aria-describedby={position ? id : undefined}
        onMouseEnter={show}
        onMouseLeave={hide}
        onFocus={show}
        onBlur={hide}
        onKeyDown={(e) => e.key === 'Escape' && hide()}
        onClick={(e) => {
          // Inside a label a click would otherwise move focus to the field.
          e.preventDefault();
          e.stopPropagation();
          if (position) {
            hide();
          } else {
            show();
          }
        }}
      >
        {children ?? '?'}
      </span>
      {position && (
        <span id={id} role="tooltip" className="help-tip" style={{ left: position.left, top: position.top, width: WIDTH }}>
          <strong>{entry.title}</strong>
          {entry.text}
        </span>
      )}
    </>
  );
}