import Notice from '../components/Notice';
import CurrencySelect from '../components/CurrencySelect';
import { useEffect, useState } from 'react';
import Help from '../help/Help';
import {
  clearInstrumentImage,
  fetchInstrumentImageUrl,
  fetchInstruments,
  saveInstrument,
  setInstrumentImage,
  type DistributionPolicy,
  type Instrument,
  type Replication,
} from '../api';
import { fractionToPercent, percentToFraction } from '../format';

type Props = { instrumentId: number; onClose: () => void; onSaved: () => void };

/** Card of one instrument: facts that XTB reports do not contain, entered by the user. */
export default function InstrumentDialog({ instrumentId, onClose, onSaved }: Props) {
  const [instrument, setInstrument] = useState<Instrument | null>(null);
  const [isin, setIsin] = useState('');
  const [currency, setCurrency] = useState('');
  const [policy, setPolicy] = useState<DistributionPolicy | ''>('');
  const [replication, setReplication] = useState<Replication | ''>('');
  const [terPercent, setTerPercent] = useState('');
  const [notes, setNotes] = useState('');
  const [imageUrl, setImageUrl] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  function load(card: Instrument) {
    setInstrument(card);
    setIsin(card.isin ?? '');
    setCurrency(card.currency ?? '');
    setPolicy(card.distributionPolicy ?? '');
    setReplication(card.replication ?? '');
    setTerPercent(fractionToPercent(card.ter));
    setNotes(card.notes ?? '');
  }

  useEffect(() => {
    fetchInstruments()
      .then((all) => {
        const card = all.find((item) => item.id === instrumentId);
        if (card) {
          load(card);
        } else {
          setError('Nie znaleziono instrumentu.');
        }
      })
      .catch((e: Error) => setError(e.message));
  }, [instrumentId]);

  useEffect(() => {
    if (!instrument?.hasImage) {
      setImageUrl(null);
      return;
    }
    let url: string | null = null;
    let cancelled = false;
    fetchInstrumentImageUrl(instrumentId)
      .then((created) => {
        if (cancelled) {
          URL.revokeObjectURL(created);
        } else {
          url = created;
          setImageUrl(created);
        }
      })
      .catch(() => setImageUrl(null));
    return () => {
      cancelled = true;
      if (url) {
        URL.revokeObjectURL(url);
      }
    };
  }, [instrumentId, instrument?.hasImage]);

  async function save() {
    setError(null);
    setSaving(true);
    try {
      const card = await saveInstrument(instrumentId, {
        isin: isin.trim() || null,
        currency: currency.trim() || null,
        distributionPolicy: policy || null,
        replication: replication || null,
        ter: percentToFraction(terPercent),
        notes: notes.trim() || null,
      });
      load(card);
      onSaved();
      onClose();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setSaving(false);
    }
  }

  async function chooseImage() {
    setError(null);
    const path = await window.richplanner.pickFile('image');
    if (!path) {
      return;
    }
    try {
      setInstrument(await setInstrumentImage(instrumentId, path));
      onSaved();
    } catch (e) {
      setError((e as Error).message);
    }
  }

  async function removeImage() {
    setError(null);
    try {
      await clearInstrumentImage(instrumentId);
      setInstrument((current) => (current ? { ...current, hasImage: false } : current));
      onSaved();
    } catch (e) {
      setError((e as Error).message);
    }
  }

  return (
    <div className="overlay" onClick={onClose}>
      <div className="dialog" role="dialog" aria-modal="true" onClick={(e) => e.stopPropagation()}>
        <h2>{instrument ? `${instrument.ticker} · ${instrument.name}` : 'Karta instrumentu'}</h2>
        <p className="muted small">
          Raport XTB nie zawiera tych danych, więc wpisujesz je sam. Aplikacja działa offline i nie pobiera ich
          z internetu.
        </p>

        {instrument && (
          <div className="form">
            <div className="image-row">
              <div className="image-box">
                {imageUrl ? <img src={imageUrl} alt={instrument.ticker} /> : <span className="muted">brak obrazu</span>}
              </div>
              <div className="stack">
                <button className="btn" onClick={chooseImage}>
                  Wybierz obraz…
                </button>
                {instrument.hasImage && (
                  <button className="btn remove" onClick={removeImage}>
                    Usuń obraz
                  </button>
                )}
              </div>
            </div>

            <label>
              <span>ISIN<Help term="isin" /></span>
              <input value={isin} onChange={(e) => setIsin(e.target.value)} placeholder="np. IE00B6R52259" />
            </label>
            {instrument.domicile && <p className="muted small">Kraj rejestracji funduszu: {instrument.domicile}</p>}

            <label>
              <span>Waluta notowania<Help term="quoteCurrency" /></span>
              <CurrencySelect label="Waluta notowania" value={currency} onChange={setCurrency} allowEmpty />
            </label>
            <p className="muted small">
              Waluta, w której instrument jest notowany na giełdzie (np. USD dla ISAC.UK). Gotówka i wartości w
              aplikacji zostają w PLN.
            </p>

            <label>
              <span>Polityka dywidend<Help term="distribution" /></span>
              <select value={policy} onChange={(e) => setPolicy(e.target.value as DistributionPolicy | '')}>
                <option value="">nie podano</option>
                <option value="ACCUMULATING">akumulacyjny</option>
                <option value="DISTRIBUTING">dystrybucyjny</option>
              </select>
            </label>

            <label>
              <span>Replikacja<Help term="replication" /></span>
              <select value={replication} onChange={(e) => setReplication(e.target.value as Replication | '')}>
                <option value="">nie podano</option>
                <option value="PHYSICAL">fizyczna</option>
                <option value="SYNTHETIC">syntetyczna</option>
              </select>
            </label>

            <label>
              <span>TER (% rocznie)<Help term="ter" /></span>
              <input value={terPercent} onChange={(e) => setTerPercent(e.target.value)} placeholder="np. 0,20" />
            </label>

            <label>
              Notatki
              <textarea rows={3} value={notes} onChange={(e) => setNotes(e.target.value)} />
            </label>
          </div>
        )}

        {error && <Notice kind="fail" where="Karta instrumentu">{error}</Notice>}

        <div className="actions">
          <button className="btn ghost" onClick={onClose}>
            Anuluj
          </button>
          <button className="btn primary" onClick={save} disabled={!instrument || saving}>
            Zapisz
          </button>
        </div>
      </div>
    </div>
  );
}
