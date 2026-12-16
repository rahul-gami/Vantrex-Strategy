import { useCallback, useEffect, useState } from 'react';
import { Layers, RefreshCw } from 'lucide-react';
import { apiRequest, SlotCardDto, TradingEnvironment } from '../lib/api';

interface TradingSlotsPanelProps {
  environment: TradingEnvironment;
}

export function TradingSlotsPanel({ environment }: TradingSlotsPanelProps) {
  const [slots, setSlots] = useState<SlotCardDto[]>([]);
  const [error, setError] = useState<string | null>(null);

  const loadSlots = useCallback(async () => {
    try {
      setError(null);
      const data = await apiRequest<SlotCardDto[]>(`/api/v1/slots/${environment}`);
      setSlots(data);
    } catch (err) {
      const msg =
        typeof err === 'object' && err !== null && 'message' in err
          ? String((err as { message: unknown }).message)
          : 'Failed to load trading slots.';
      setError(msg);
    }
  }, [environment]);

  useEffect(() => {
    void loadSlots();
  }, [loadSlots]);

  return (
    <section className="rounded-xl border border-slate-800 bg-[#121824] p-5 space-y-4">
      <div className="flex items-center justify-between gap-3">
        <div className="flex items-center gap-2.5">
          <Layers className="h-4 w-4 text-cyan-400" />
          <div>
            <h2 className="text-sm font-semibold text-slate-100">
              Three Independent Active Trading Slots ({environment})
            </h2>
            <p className="text-xs text-slate-400">
              Maximum 3 concurrent trades; each slot maintains isolated capital reservation and manual exit ownership.
            </p>
          </div>
        </div>
        <button
          type="button"
          onClick={loadSlots}
          className="inline-flex items-center gap-1.5 rounded-lg border border-slate-700 bg-[#0B0F17] px-3 py-1.5 text-xs text-slate-300 hover:bg-slate-800"
        >
          <RefreshCw className="h-3.5 w-3.5" />
          Refresh Slots
        </button>
      </div>

      {error && (
        <div role="alert" className="rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-2 text-xs text-rose-300">
          {error}
        </div>
      )}

      <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
        {slots.map((slot) => (
          <article
            key={slot.slotNumber}
            className="rounded-lg border border-slate-800 bg-[#0B0F17] p-4 flex flex-col justify-between space-y-3"
          >
            <div>
              <div className="flex items-center justify-between">
                <span className="text-xs font-semibold text-slate-300">Slot {slot.slotNumber}</span>
                <span
                  className={`rounded-full px-2 py-0.5 text-[10px] font-semibold border ${
                    slot.status === 'EMPTY'
                      ? 'border-slate-700 bg-slate-800/80 text-slate-300'
                      : slot.status === 'ACTIVE'
                        ? 'border-emerald-500/40 bg-emerald-500/15 text-emerald-300'
                        : 'border-amber-500/40 bg-amber-500/15 text-amber-300'
                  }`}
                >
                  {slot.status}
                </span>
              </div>

              {slot.symbol ? (
                <div className="mt-2 space-y-1.5 text-xs">
                  <div className="flex items-baseline justify-between">
                    <span className="text-base font-semibold text-slate-100">{slot.symbol}</span>
                    <span className="font-mono text-cyan-300">Level {slot.currentLevelReached}/4</span>
                  </div>
                  <div className="grid grid-cols-2 gap-1.5 text-[11px] text-slate-400">
                    <div>Weighted Avg: {slot.weightedAvgBuyPrice ?? '—'}</div>
                    <div>Next Trigger: {slot.nextBuyTriggerPrice ?? '—'}</div>
                    <div>Deployed: {Number(slot.deployedInvestmentUsdt).toFixed(2)} USDT</div>
                    <div>Reserved: {Number(slot.reservedUsdt).toFixed(2)} USDT</div>
                  </div>
                </div>
              ) : (
                <div className="mt-3 text-xs text-slate-400">
                  {slot.lastEventSummary ?? 'Empty — ready for eligible Top 3 candidate when Bot is ON.'}
                </div>
              )}
            </div>

            {slot.symbol && (
              <button
                type="button"
                disabled
                title="Manual Exit workflow unlocks in Phase 6"
                className="w-full rounded-md border border-rose-500/40 bg-rose-500/10 px-3 py-1.5 text-xs font-medium text-rose-300 opacity-70"
              >
                Manual Exit ({slot.symbol})
              </button>
            )}
          </article>
        ))}
      </div>
    </section>
  );
}
