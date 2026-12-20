type Props = {
  kind: 'fail' | 'ok';
  /** Names the part of the screen the message belongs to, so it is clear where to look. */
  where: string;
  children: string;
};

/** A message shown right inside the section it is about, with that section's name on it. */
export default function Notice({ kind, where, children }: Props) {
  return (
    <div className={`notice ${kind}`} role={kind === 'fail' ? 'alert' : 'status'}>
      <span className="notice-where">{kind === 'fail' ? 'Problem' : 'Gotowe'} · {where}</span>
      <span>{children}</span>
    </div>
  );
}