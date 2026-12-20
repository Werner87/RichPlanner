type Preset = { value: string; label: string };

type Props = {
  /** The percent as typed text ("19", "2,5"), or "" while a custom value is still being entered. */
  value: string;
  onChange: (percent: string) => void;
  presets: Preset[];
  label: string;
};

/** A list of usual values plus "own value", which shows a field. Typing is the exception, not the rule. */
export default function PercentChoice({ value, onChange, presets, label }: Props) {
  const isPreset = presets.some((preset) => preset.value === value);
  return (
    <span className="percent-choice">
      <select
        aria-label={label}
        value={isPreset ? value : 'custom'}
        onChange={(e) => onChange(e.target.value === 'custom' ? (isPreset ? '' : value) : e.target.value)}
      >
        {presets.map((preset) => (
          <option key={preset.value} value={preset.value}>
            {preset.label}
          </option>
        ))}
        <option value="custom">Własna wartość…</option>
      </select>
      {!isPreset && (
        <label className="inline">
          <input value={value} onChange={(e) => onChange(e.target.value)} inputMode="decimal" aria-label={`${label}: własna wartość`} placeholder="np. 8,5" />%
        </label>
      )}
    </span>
  );
}