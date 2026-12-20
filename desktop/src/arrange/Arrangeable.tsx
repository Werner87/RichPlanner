import {
  useCallback,
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
  type DragEvent,
  type ReactNode,
} from 'react';

/** The direct children that count as movable modules: cards, tile rows and dashboard widgets. */
const DEFAULT_SELECTOR = ':scope > section, :scope > .tiles, :scope > .card:not(.empty), :scope > .widget';

const storageKey = (pageId: string) => `arrange:${pageId}`;

type Entry = { key: string; el: HTMLElement };

/** New order after dropping `dragged` before or after `target`. Pure, so it is easy to reason about. */
export function reorderKeys(order: string[], dragged: string, target: string, after: boolean): string[] {
  if (dragged === target) {
    return order;
  }
  const rest = order.filter((key) => key !== dragged);
  const at = rest.indexOf(target);
  if (at < 0) {
    return order;
  }
  rest.splice(after ? at + 1 : at, 0, dragged);
  return rest;
}

function readSaved(pageId: string): string[] {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(storageKey(pageId)) ?? '[]');
    return Array.isArray(parsed) ? parsed.filter((item): item is string => typeof item === 'string') : [];
  } catch {
    return [];
  }
}

function prefersReducedMotion(): boolean {
  return window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

/** Modules in document order, each with a stable key: its data-module, else its heading, else its position. */
function entriesOf(container: HTMLElement, selector: string): Entry[] {
  const seen = new Map<string, number>();
  return Array.from(container.querySelectorAll<HTMLElement>(selector)).map((el, index) => {
    const raw = el.dataset.module ?? el.querySelector('h2')?.textContent?.replace(/\?\s*$/, '').trim() ?? '';
    const name = raw || `module-${index}`;
    const count = (seen.get(name) ?? 0) + 1;
    seen.set(name, count);
    return { key: count === 1 ? name : `${name}#${count}`, el };
  });
}

/**
 * Lets the modules take each other's places using CSS `order`, so React's own tree is never touched.
 * Everything that is not a module keeps its place, which keeps a banner next to what follows it.
 * With `saved` = null only the markers are set (the owner changes the order itself).
 */
function applyOrder(container: HTMLElement, selector: string, saved: string[] | null) {
  const entries = entriesOf(container, selector);
  entries.forEach((entry, i) => {
    entry.el.classList.add('arrange-module');
    entry.el.style.setProperty('--i', String(i));
  });
  if (saved === null) {
    return;
  }
  const children = Array.from(container.children) as HTMLElement[];
  const slots = entries.map((entry) => children.indexOf(entry.el));
  const byKey = new Map(entries.map((entry) => [entry.key, entry]));
  const wanted = [...new Set(saved)].filter((key) => byKey.has(key));
  const ordered = [...wanted, ...entries.map((entry) => entry.key).filter((key) => !wanted.includes(key))];
  ordered.forEach((key, i) => {
    byKey.get(key)!.el.style.order = String(slots[i]);
  });
  const modules = new Set(entries.map((entry) => entry.el));
  children.forEach((child, i) => {
    if (!modules.has(child)) {
      child.style.order = String(i);
    }
  });
}

function visualOrder(entries: Entry[], controlled: boolean): Entry[] {
  if (controlled) {
    return entries;
  }
  const slot = (entry: Entry, fallback: number) => (entry.el.style.order === '' ? fallback : Number(entry.el.style.order));
  return entries
    .map((entry, i) => ({ entry, at: slot(entry, i) }))
    .sort((a, b) => a.at - b.at)
    .map((item) => item.entry);
}

function snapshot(entries: Entry[]): Map<HTMLElement, DOMRect> {
  return new Map(entries.map((entry) => [entry.el, entry.el.getBoundingClientRect()]));
}

/** FLIP: modules glide from where they were to where they are now. */
function glide(before: Map<HTMLElement, DOMRect>) {
  if (prefersReducedMotion()) {
    return;
  }
  const moved: HTMLElement[] = [];
  before.forEach((rect, el) => {
    const now = el.getBoundingClientRect();
    const dx = rect.left - now.left;
    const dy = rect.top - now.top;
    if (Math.abs(dx) < 1 && Math.abs(dy) < 1) {
      return;
    }
    el.style.transition = 'none';
    el.style.transform = `translate(${dx}px, ${dy}px)`;
    moved.push(el);
  });
  if (moved.length === 0) {
    return;
  }
  void document.body.offsetHeight;
  requestAnimationFrame(() => {
    moved.forEach((el) => {
      el.style.transition = 'transform 320ms cubic-bezier(0.2, 0.8, 0.2, 1)';
      el.style.transform = '';
      el.addEventListener(
        'transitionend',
        () => {
          el.style.transition = '';
        },
        { once: true },
      );
    });
  });
}

type Props = {
  /** Identifies the page; the arrangement is remembered per page on this computer. */
  pageId: string;
  className?: string;
  moduleSelector?: string;
  /** When given, the owner stores the order (e.g. the dashboard layout); nothing is saved here. */
  onReorder?: (keys: string[]) => void;
  children: ReactNode;
};

/**
 * A page area whose modules can be moved with the mouse while Ctrl is held. Without Ctrl nothing is
 * draggable, so selecting text and using forms is not affected.
 */
export default function Arrangeable({ pageId, className, moduleSelector = DEFAULT_SELECTOR, onReorder, children }: Props) {
  const container = useRef<HTMLDivElement>(null);
  const dragged = useRef<Entry | null>(null);
  const pendingGlide = useRef<Map<HTMLElement, DOMRect> | null>(null);
  const controlled = onReorder !== undefined;
  const [armed, setArmed] = useState(false);
  const [custom, setCustom] = useState(() => !controlled && readSaved(pageId).length > 0);

  useEffect(() => {
    const update = (event: KeyboardEvent) => setArmed(event.ctrlKey);
    const release = () => setArmed(false);
    window.addEventListener('keydown', update);
    window.addEventListener('keyup', update);
    window.addEventListener('blur', release);
    return () => {
      window.removeEventListener('keydown', update);
      window.removeEventListener('keyup', update);
      window.removeEventListener('blur', release);
    };
  }, []);

  const armedRef = useRef(armed);
  armedRef.current = armed;

  const sync = useCallback(() => {
    const root = container.current;
    if (!root) {
      return;
    }
    applyOrder(root, moduleSelector, controlled ? null : readSaved(pageId));
    entriesOf(root, moduleSelector).forEach((entry) => {
      entry.el.draggable = armedRef.current;
    });
  }, [controlled, moduleSelector, pageId]);

  // After every render of this component, and whenever a nested component adds or removes a module.
  useLayoutEffect(() => {
    sync();
    if (pendingGlide.current) {
      glide(pendingGlide.current);
      pendingGlide.current = null;
    }
  });

  useEffect(() => {
    const root = container.current;
    if (!root) {
      return;
    }
    const observer = new MutationObserver(sync);
    observer.observe(root, { childList: true });
    return () => observer.disconnect();
  }, [sync]);

  const moduleAt = (target: EventTarget | null): Entry | null => {
    const root = container.current;
    if (!root || !(target instanceof Node)) {
      return null;
    }
    return entriesOf(root, moduleSelector).find((entry) => entry.el.contains(target)) ?? null;
  };

  const clearMarks = () => {
    container.current?.querySelectorAll('.drop-before, .drop-after, .arrange-dragging').forEach((el) => {
      el.classList.remove('drop-before', 'drop-after', 'arrange-dragging');
    });
  };

  const isAfter = (entry: Entry, event: DragEvent) => {
    const rect = entry.el.getBoundingClientRect();
    const rootWidth = container.current?.getBoundingClientRect().width ?? rect.width;
    // A module that spans (nearly) the whole width is ordered top to bottom, narrower ones left to right.
    return rect.width > rootWidth * 0.8
      ? event.clientY > rect.top + rect.height / 2
      : event.clientX > rect.left + rect.width / 2;
  };

  const onDragStart = (event: DragEvent) => {
    const entry = moduleAt(event.target);
    if (!armedRef.current || !entry) {
      event.preventDefault();
      return;
    }
    dragged.current = entry;
    event.dataTransfer.effectAllowed = 'move';
    event.dataTransfer.setData('text/plain', entry.key);
    entry.el.classList.add('arrange-dragging');
  };

  const onDragOver = (event: DragEvent) => {
    if (!dragged.current) {
      return;
    }
    event.preventDefault();
    event.dataTransfer.dropEffect = 'move';
    container.current?.querySelectorAll('.drop-before, .drop-after').forEach((el) => el.classList.remove('drop-before', 'drop-after'));
    const target = moduleAt(event.target);
    if (target && target.el !== dragged.current.el) {
      target.el.classList.add(isAfter(target, event) ? 'drop-after' : 'drop-before');
    }
  };

  const commit = (root: HTMLElement, order: string[]) => {
    const before = snapshot(entriesOf(root, moduleSelector));
    if (onReorder) {
      pendingGlide.current = before;
      onReorder(order);
      return;
    }
    const previous = readSaved(pageId);
    localStorage.setItem(storageKey(pageId), JSON.stringify([...order, ...previous.filter((key) => !order.includes(key))]));
    applyOrder(root, moduleSelector, readSaved(pageId));
    glide(before);
    setCustom(true);
  };

  const onDrop = (event: DragEvent) => {
    const root = container.current;
    const moving = dragged.current;
    const target = moduleAt(event.target);
    clearMarks();
    dragged.current = null;
    if (!root || !moving || !target || target.el === moving.el) {
      return;
    }
    event.preventDefault();
    const order = visualOrder(entriesOf(root, moduleSelector), controlled).map((entry) => entry.key);
    commit(root, reorderKeys(order, moving.key, target.key, isAfter(target, event)));
  };

  const onDragEnd = () => {
    clearMarks();
    dragged.current = null;
  };

  const reset = () => {
    const root = container.current;
    if (!root) {
      return;
    }
    const before = snapshot(entriesOf(root, moduleSelector));
    localStorage.removeItem(storageKey(pageId));
    applyOrder(root, moduleSelector, []);
    glide(before);
    setCustom(false);
  };

  return (
    <>
      <div className={armed ? 'arrange-hint armed' : 'arrange-hint'}>
        <span>
          <kbd>Ctrl</kbd> + przeciągnięcie zmienia kolejność modułów
        </span>
        {custom && !controlled && (
          <button className="link" onClick={reset}>
            Przywróć kolejność
          </button>
        )}
      </div>
      <div
        ref={container}
        data-arrange=""
        data-armed={armed ? 'true' : 'false'}
        className={className ?? 'arrange'}
        onDragStart={onDragStart}
        onDragOver={onDragOver}
        onDrop={onDrop}
        onDragEnd={onDragEnd}
      >
        {children}
      </div>
    </>
  );
}