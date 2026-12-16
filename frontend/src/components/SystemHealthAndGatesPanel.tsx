import { useCallback, useEffect, useState } from 'react';
import { Activity, ShieldAlert } from 'lucide-react';
import { apiRequest, OwnerDecisionGateDto, SystemHealthSnapshot } from '../lib/api';

interface Props {
  health: SystemHealthSnapshot | null;
}

export function SystemHealthAndGatesPanel({ health }: Props) {
  const [gates, setGates] = useState<OwnerDecisionGateDto[]>([]);
  const [showGates, setShowGates] = useState(false);

  const loadGates = useCallback(async () => {
    try {
      const data = await apiRequest<OwnerDecisionGateDto[]>('/api/v1/decision-gates');
      setGates(data);
    } catch {
      // Non-blocking
    }
  }, []);

  useEffect(() => {
    void loadGates();
  }, [loadGates]);

  return (
    <section className="rounded-xl border border-slate-800 bg-[#121824] p-5 space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2.5">
          <Activity className="h-4 w-4 text-cyan-400" />
          <div>
            <h2 className="text-sm font-semibold text-slate-100">System Health &amp; Live Readiness Gates</h2>
            <p className="text-xs text-slate-400">
              Component latency, stream/worker status, and owner decision gates required before Live trading.
            </p>
          </div>
        </div>
        <button
          type="button"
          onClick={() => setShowGates((v) => !v)}
          className="inline-flex items-center gap-1.5 rounded-lg border border-slate-700 bg-[#0B0F17] px-3 py-1.5 text-xs text-slate-300 hover:bg-slate-800"
        >
          <ShieldAlert className="h-3.5 w-3.5 text-amber-400" />
          {showGates ? 'Hide Decision Gates' : `View Decision Gates (${gates.length})`}
        </button>
      </div>

      {health && (
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-4">
          {health.components.map((comp) => (
            <div key={comp.component} className="rounded-lg border border-slate-800 bg-[#0B0F17] p-3 text-xs">
              <div className="flex items-center justify-between">
                <span className="font-semibold text-slate-200">{comp.component}</span>
                <span
                  className={`rounded-full px-2 py-0.5 text-[10px] font-semibold border ${
                    comp.status === 'UP'
                      ? 'border-emerald-500/40 bg-emerald-500/15 text-emerald-300'
                      : 'border-amber-500/40 bg-amber-500/15 text-amber-300'
                  }`}
                >
                  {comp.status}
                </span>
              </div>
              <div className="mt-1 text-[11px] text-slate-400">
                Latency: {comp.latencyMs ?? 0} ms
              </div>
              {comp.errorMessage && (
                <div className="mt-1 text-[11px] text-slate-400 truncate" title={comp.errorMessage}>
                  {comp.errorMessage}
                </div>
              )}
            </div>
          ))}
        </div>
      )}

      {showGates && (
        <div className="space-y-2 border-t border-slate-800 pt-3">
          <div className="text-xs text-amber-300">
            Unconfirmed gates blocking Live mode: {health?.unconfirmedLiveGateCount ?? '—'}
          </div>
          <div className="grid grid-cols-1 gap-2 md:grid-cols-2">
            {gates.map((g) => (
              <div
                key={g.decisionKey}
                className="rounded-lg border border-slate-800 bg-[#0B0F17] p-3 text-xs space-y-1"
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="font-mono font-semibold text-slate-200">{g.decisionKey}</span>
                  <span
                    className={`rounded px-1.5 py-0.5 text-[10px] font-semibold ${
                      g.gateStatus === 'CONFIRMED_LIVE'
                        ? 'bg-emerald-500/20 text-emerald-300'
                        : g.gateStatus === 'CONFIRMED_DEMO_ONLY'
                          ? 'bg-cyan-500/20 text-cyan-300'
                          : 'bg-amber-500/20 text-amber-300'
                    }`}
                  >
                    {g.gateStatus}
                  </span>
                </div>
                <p className="text-[11px] text-slate-400">{g.description}</p>
              </div>
            ))}
          </div>
        </div>
      )}
    </section>
  );
}
