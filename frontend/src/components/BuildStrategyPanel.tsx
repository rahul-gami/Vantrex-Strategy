import { FormEvent, useCallback, useEffect, useState } from 'react';
import { Calculator, CheckCircle2, Lock, ShieldAlert } from 'lucide-react';
import { apiRequest, StrategyViewDto } from '../lib/api';

interface BuildStrategyPanelProps {
  onStrategyUpdated?: () => void;
}

export function BuildStrategyPanel({ onStrategyUpdated }: BuildStrategyPanelProps) {
  const [strategy, setStrategy] = useState<StrategyViewDto | null>(null);
  const [level1Input, setLevel1Input] = useState('100');
  const [saving, setSaving] = useState(false);
  const [feedback, setFeedback] = useState<{ kind: 'success' | 'error'; text: string } | null>(null);

  const loadStrategy = useCallback(async () => {
    try {
      const data = await apiRequest<StrategyViewDto>('/api/v1/strategy');
      setStrategy(data);
      setLevel1Input(String(Number(data.level1AmountUsdt)));
    } catch (err) {
      const msg =
        typeof err === 'object' && err !== null && 'message' in err
          ? String((err as { message: unknown }).message)
          : 'Failed to load Build Strategy.';
      setFeedback({ kind: 'error', text: msg });
    }
  }, []);

  useEffect(() => {
    void loadStrategy();
  }, [loadStrategy]);

  const parsedX = Number(level1Input);
  const validX = !Number.isNaN(parsedX) && parsedX > 0;
  const previewL2 = validX ? parsedX * 3 : 0;
  const previewL3 = validX ? parsedX * 9 : 0;
  const previewL4 = validX ? parsedX * 27 : 0;
  const preview40x = validX ? parsedX * 40 : 0;
  const previewFee3x = validX ? preview40x * 2 * 0.001 * 3 : 0;

  async function handleSave(event: FormEvent) {
    event.preventDefault();
    if (!validX) return;
    setSaving(true);
    setFeedback(null);
    try {
      const updated = await apiRequest<StrategyViewDto>('/api/v1/strategy', {
        method: 'PUT',
        body: JSON.stringify({ level1AmountUsdt: level1Input }),
      });
      setStrategy(updated);
      onStrategyUpdated?.();
      setFeedback({
        kind: 'success',
        text: `Saved Strategy v${updated.versionNumber}: X=${Number(updated.level1AmountUsdt)} USDT (40X=${Number(updated.totalPrincipal40xUsdt)} USDT).`,
      });
    } catch (err) {
      const msg =
        typeof err === 'object' && err !== null && 'message' in err
          ? String((err as { message: unknown }).message)
          : 'Failed to update Build Strategy.';
      setFeedback({ kind: 'error', text: msg });
    } finally {
      setSaving(false);
    }
  }

  const editLocked = strategy ? !strategy.editAllowed : false;

  return (
    <section className="rounded-xl border border-slate-800 bg-[#121824] p-5 space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2.5">
          <Calculator className="h-4 w-4 text-cyan-400" />
          <div>
            <h2 className="text-sm font-semibold text-slate-100">
              Build Strategy — Fixed Four-Level Averaging (1X / 3X / 9X / 27X)
            </h2>
            <p className="text-xs text-slate-400">
              Set Level 1 amount X in USDT. Levels 2–4, 40X principal, and 3x fee reserve calculate automatically.
            </p>
          </div>
        </div>
        {strategy && (
          <span className="rounded-full border border-slate-700 bg-[#0B0F17] px-2.5 py-0.5 text-[11px] font-mono text-slate-300">
            Active v{strategy.versionNumber} | Profit Basis: {strategy.profitTargetBasis}
          </span>
        )}
      </div>

      {editLocked && strategy?.editBlockedReason && (
        <div
          role="alert"
          className="flex items-center gap-2 rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-2 text-xs text-rose-200"
        >
          <Lock className="h-4 w-4 shrink-0 text-rose-400" />
          <span>{strategy.editBlockedReason}</span>
        </div>
      )}

      {feedback && (
        <div
          role="status"
          className={`flex items-center gap-2 rounded-lg border px-3 py-2 text-xs ${
            feedback.kind === 'success'
              ? 'border-emerald-500/40 bg-emerald-500/10 text-emerald-200'
              : 'border-rose-500/40 bg-rose-500/10 text-rose-200'
          }`}
        >
          {feedback.kind === 'success' ? (
            <CheckCircle2 className="h-4 w-4 shrink-0 text-emerald-400" />
          ) : (
            <ShieldAlert className="h-4 w-4 shrink-0 text-rose-400" />
          )}
          <span>{feedback.text}</span>
        </div>
      )}

      <form onSubmit={handleSave} className="grid grid-cols-1 gap-4 lg:grid-cols-12 items-end">
        <div className="lg:col-span-3">
          <label htmlFor="strategy-x" className="block text-xs font-medium text-slate-300 mb-1.5">
            Level 1 Amount X (USDT)
          </label>
          <input
            id="strategy-x"
            type="number"
            step="0.01"
            min="0.01"
            required
            disabled={editLocked}
            value={level1Input}
            onChange={(e) => setLevel1Input(e.target.value)}
            className="w-full rounded-lg border border-slate-700 bg-[#0B0F17] px-3 py-2 text-sm font-mono text-slate-100 focus:border-cyan-500 focus:outline-none disabled:opacity-50"
          />
        </div>

        <div className="lg:col-span-7 grid grid-cols-2 gap-2 sm:grid-cols-5">
          <LevelBox label="L1 (1X)" value={validX ? parsedX : 0} />
          <LevelBox label="L2 (3X, -5%)" value={previewL2} />
          <LevelBox label="L3 (9X, -5%)" value={previewL3} />
          <LevelBox label="L4 (27X, -5%)" value={previewL4} />
          <LevelBox label="40X + 3x Fee" value={preview40x + previewFee3x} highlight />
        </div>

        <div className="lg:col-span-2 flex justify-end">
          <button
            type="submit"
            disabled={saving || editLocked || !validX}
            className="w-full rounded-lg bg-cyan-600 px-4 py-2 text-xs font-medium text-white hover:bg-cyan-500 disabled:opacity-40"
          >
            {saving ? 'Saving...' : 'Save Strategy'}
          </button>
        </div>
      </form>
    </section>
  );
}

function LevelBox({ label, value, highlight = false }: { label: string; value: number; highlight?: boolean }) {
  return (
    <div className="rounded-lg border border-slate-800 bg-[#0B0F17] p-2.5">
      <div className="text-[10px] text-slate-400">{label}</div>
      <div className={`mt-0.5 text-xs font-semibold tabular-nums ${highlight ? 'text-cyan-300' : 'text-slate-100'}`}>
        {value.toLocaleString(undefined, { maximumFractionDigits: 2 })} USDT
      </div>
    </div>
  );
}
