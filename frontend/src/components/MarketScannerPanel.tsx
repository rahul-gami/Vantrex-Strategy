import { useCallback, useEffect, useState } from 'react';
import { ArrowDownRight, Filter, Radar, RefreshCw, Sparkles } from 'lucide-react';
import { apiRequest, MarketViewResponse, ScanSummary, TradingEnvironment } from '../lib/api';

interface MarketScannerPanelProps {
  environment: TradingEnvironment;
}

export function MarketScannerPanel({ environment }: MarketScannerPanelProps) {
  const [view, setView] = useState<MarketViewResponse | null>(null);
  const [tab, setTab] = useState<'eligible' | 'excluded'>('eligible');
  const [scanning, setScanning] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadMarketView = useCallback(async () => {
    try {
      setError(null);
      const data = await apiRequest<MarketViewResponse>(`/api/v1/market/${environment}`);
      setView(data);
    } catch (err) {
      const msg =
        typeof err === 'object' && err !== null && 'message' in err
          ? String((err as { message: unknown }).message)
          : 'Failed to load market scanner data.';
      setError(msg);
    }
  }, [environment]);

  useEffect(() => {
    void loadMarketView();
  }, [loadMarketView]);

  async function handleRunScan() {
    setScanning(true);
    setError(null);
    try {
      await apiRequest<ScanSummary>(`/api/v1/market/${environment}/scan`, { method: 'POST' });
      await loadMarketView();
    } catch (err) {
      const msg =
        typeof err === 'object' && err !== null && 'message' in err
          ? String((err as { message: unknown }).message)
          : 'Market scan failed.';
      setError(msg);
    } finally {
      setScanning(false);
    }
  }

  return (
    <section className="rounded-xl border border-slate-800 bg-[#121824] p-5 space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div className="flex items-center gap-2.5">
          <Radar className="h-4 w-4 text-cyan-400" />
          <div>
            <h2 className="text-sm font-semibold text-slate-100">
              Market Priority List &amp; Dynamic Top 3 ({environment})
            </h2>
            <p className="text-xs text-slate-400">
              6 mandatory filters applied before ranking; sorted by largest 24h decline. Continues updating while Bot is OFF.
            </p>
          </div>
        </div>

        <button
          type="button"
          disabled={scanning}
          onClick={handleRunScan}
          className="inline-flex items-center gap-1.5 rounded-lg border border-cyan-500/40 bg-cyan-500/10 px-3 py-1.5 text-xs font-medium text-cyan-300 hover:bg-cyan-500/20 disabled:opacity-40"
        >
          <RefreshCw className={`h-3.5 w-3.5 ${scanning ? 'animate-spin' : ''}`} />
          {scanning ? 'Scanning Binance...' : 'Run Market Scan'}
        </button>
      </div>

      {error && (
        <div role="alert" className="rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-2 text-xs text-rose-300">
          {error}
        </div>
      )}

      {/* Dynamic Top 3 Waiting Queue */}
      <div>
        <div className="flex items-center gap-2 mb-2.5 text-xs font-medium text-slate-300">
          <Sparkles className="h-3.5 w-3.5 text-cyan-400" />
          <span>Dynamic Top 3 Waiting Queue (Non-Active Eligible Coins)</span>
        </div>
        {view && view.top3.length > 0 ? (
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
            {view.top3.map((coin, idx) => (
              <div
                key={coin.symbol}
                className="rounded-lg border border-cyan-500/30 bg-[#0B0F17] p-3.5 flex items-center justify-between"
              >
                <div>
                  <div className="flex items-center gap-2">
                    <span className="rounded bg-cyan-500/15 px-1.5 py-0.5 text-[10px] font-semibold text-cyan-300">
                      TOP {idx + 1} (Rank #{coin.priorityRank})
                    </span>
                  </div>
                  <div className="mt-1.5 text-sm font-semibold text-slate-100">{coin.symbol}</div>
                  <div className="text-[11px] text-slate-400 tabular-nums">
                    Price: {coin.lastPrice ?? '—'} USDT | Vol: {Number(coin.quoteVolume24hUsdt ?? 0).toLocaleString()}
                  </div>
                </div>
                <div className="text-right">
                  <div className="inline-flex items-center gap-1 text-sm font-semibold text-rose-400 tabular-nums">
                    <ArrowDownRight className="h-4 w-4" />
                    {Number(coin.priceChange24hPct ?? 0).toFixed(2)}%
                  </div>
                  <div className="text-[10px] text-emerald-400 mt-0.5">All 4 levels valid</div>
                </div>
              </div>
            ))}
          </div>
        ) : (
          <div className="rounded-lg border border-dashed border-slate-800 bg-[#0B0F17] px-4 py-5 text-center text-xs text-slate-400">
            No Top 3 candidates scanned yet. Click &ldquo;Run Market Scan&rdquo; to fetch live Binance Spot USDT markets.
          </div>
        )}
      </div>

      {/* Tabs: Eligible Priority List vs Excluded Coins */}
      <div>
        <div className="flex items-center justify-between border-b border-slate-800 pb-2 mb-3">
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => setTab('eligible')}
              className={`rounded-md px-3 py-1 text-xs font-medium ${
                tab === 'eligible'
                  ? 'bg-cyan-500/15 text-cyan-300 border border-cyan-500/40'
                  : 'text-slate-400 hover:text-slate-200'
              }`}
            >
              Eligible Priority ({view?.eligibleCount ?? 0})
            </button>
            <button
              type="button"
              onClick={() => setTab('excluded')}
              className={`inline-flex items-center gap-1.5 rounded-md px-3 py-1 text-xs font-medium ${
                tab === 'excluded'
                  ? 'bg-slate-800 text-slate-100 border border-slate-700'
                  : 'text-slate-400 hover:text-slate-200'
              }`}
            >
              <Filter className="h-3 w-3" />
              Excluded ({view ? view.totalScanned - view.eligibleCount : 0})
            </button>
          </div>
          <span className="text-[11px] text-slate-400">
            Total evaluated: {view?.totalScanned ?? 0}
          </span>
        </div>

        {tab === 'eligible' ? (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead className="border-b border-slate-800 text-slate-400">
                <tr>
                  <th className="py-2 pr-3 font-medium">Priority</th>
                  <th className="py-2 pr-3 font-medium">Symbol</th>
                  <th className="py-2 pr-3 font-medium">24h Change</th>
                  <th className="py-2 pr-3 font-medium">Price (USDT)</th>
                  <th className="py-2 pr-3 font-medium">24h Vol (USDT)</th>
                  <th className="py-2 pr-3 font-medium">Spread %</th>
                  <th className="py-2 font-medium">Depth (USDT)</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-800/60">
                {(view?.eligibleList ?? []).map((row) => (
                  <tr key={row.symbol}>
                    <td className="py-2 pr-3 font-mono text-slate-300">#{row.priorityRank}</td>
                    <td className="py-2 pr-3 font-semibold text-slate-100">
                      {row.symbol}{' '}
                      {row.inTop3 && (
                        <span className="ml-1 rounded bg-cyan-500/15 px-1.5 py-0.5 text-[10px] text-cyan-300">
                          TOP 3
                        </span>
                      )}
                    </td>
                    <td className="py-2 pr-3 font-mono tabular-nums text-rose-400">
                      {Number(row.priceChange24hPct ?? 0).toFixed(2)}%
                    </td>
                    <td className="py-2 pr-3 font-mono tabular-nums text-slate-200">{row.lastPrice}</td>
                    <td className="py-2 pr-3 font-mono tabular-nums text-slate-300">
                      {Number(row.quoteVolume24hUsdt ?? 0).toLocaleString(undefined, { maximumFractionDigits: 0 })}
                    </td>
                    <td className="py-2 pr-3 font-mono tabular-nums text-slate-300">
                      {row.spreadPct ? `${Number(row.spreadPct).toFixed(3)}%` : '—'}
                    </td>
                    <td className="py-2 font-mono tabular-nums text-slate-300">
                      {row.executableDepthUsdt
                        ? Number(row.executableDepthUsdt).toLocaleString(undefined, { maximumFractionDigits: 0 })
                        : '—'}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead className="border-b border-slate-800 text-slate-400">
                <tr>
                  <th className="py-2 pr-3 font-medium">Symbol</th>
                  <th className="py-2 pr-3 font-medium">24h Change</th>
                  <th className="py-2 font-medium">Exclusion Reason(s)</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-800/60">
                {(view?.excludedSample ?? []).map((row) => (
                  <tr key={row.symbol}>
                    <td className="py-2 pr-3 font-semibold text-slate-200">{row.symbol}</td>
                    <td className="py-2 pr-3 font-mono tabular-nums text-slate-400">
                      {row.priceChange24hPct ? `${Number(row.priceChange24hPct).toFixed(2)}%` : '—'}
                    </td>
                    <td className="py-2 text-amber-300">{row.exclusionReasons.join(' | ')}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </section>
  );
}
