import { useCallback, useEffect, useState } from 'react';
import { BarChart3, History, ScrollText, X } from 'lucide-react';
import {
  apiRequest,
  PnlAnalyticsDto,
  TradeDetailDto,
  TradeEventDto,
  TradeSummaryDto,
  TradingEnvironment,
} from '../lib/api';

interface Props {
  environment: TradingEnvironment;
}

const TRADE_FILTERS = [
  'ALL',
  'PROFITABLE',
  'LOSING',
  'PROFIT_TARGET',
  'EMERGENCY_EXIT',
  'MANUAL_EXIT',
] as const;

export function TradeHistoryAndAnalyticsPanel({ environment }: Props) {
  const [analytics, setAnalytics] = useState<PnlAnalyticsDto | null>(null);
  const [trades, setTrades] = useState<TradeSummaryDto[]>([]);
  const [events, setEvents] = useState<TradeEventDto[]>([]);
  const [filter, setFilter] = useState<string>('ALL');
  const [symbolFilter, setSymbolFilter] = useState<string>('');
  const [dateFrom, setDateFrom] = useState<string>('');
  const [dateTo, setDateTo] = useState<string>('');
  const [page, setPage] = useState<number>(1);
  const [tab, setTab] = useState<'history' | 'events'>('history');
  const [selectedDetail, setSelectedDetail] = useState<TradeDetailDto | null>(null);
  const PAGE_SIZE = 10;

  async function openTradeDetail(tradeId: string) {
    try {
      const detail = await apiRequest<TradeDetailDto>(`/api/v1/trades/${tradeId}`);
      setSelectedDetail(detail);
    } catch {
      // ignore transient fetch errors
    }
  }

  const loadAll = useCallback(async () => {
    try {
      const [a, t, e] = await Promise.all([
        apiRequest<PnlAnalyticsDto>(`/api/v1/trades/analytics/${environment}`),
        apiRequest<TradeSummaryDto[]>(`/api/v1/trades?filter=${filter}`),
        apiRequest<TradeEventDto[]>('/api/v1/events?size=50'),
      ]);
      setAnalytics(a);
      setTrades(t);
      setEvents(e);
    } catch {
      // Keep non-blocking empty state
    }
  }, [environment, filter]);

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  return (
    <div className="space-y-6">
      {/* P&L Analytics */}
      <section className="rounded-xl border border-slate-800 bg-[#121824] p-5">
        <div className="flex items-center gap-2.5 mb-4">
          <BarChart3 className="h-4 w-4 text-cyan-400" />
          <div>
            <h2 className="text-sm font-semibold text-slate-100">P&amp;L Analytics ({environment})</h2>
            <p className="text-xs text-slate-400">
              Completed realized Net P&amp;L is strictly separated from active unrealized P&amp;L.
            </p>
          </div>
        </div>

        <div className="grid grid-cols-2 gap-3 sm:grid-cols-5">
          <StatCard
            label="Realized Net P&L"
            value={`${Number(analytics?.realizedNetPnlUsdt ?? 0).toFixed(2)} USDT`}
          />
          <StatCard
            label="Active Unrealized P&L"
            value={`${Number(analytics?.activeUnrealizedPnlUsdt ?? 0).toFixed(2)} USDT`}
          />
          <StatCard
            label="Completed Trades"
            value={String(analytics?.completedTradesCount ?? 0)}
          />
          <StatCard
            label="Win / Loss"
            value={`${analytics?.winsCount ?? 0} W / ${analytics?.lossesCount ?? 0} L`}
          />
          <StatCard
            label="Actual Fees Paid"
            value={`${Number(analytics?.totalRealizedFeesUsdt ?? 0).toFixed(4)} USDT`}
          />
        </div>

        {/* Realized vs Unrealized P&L Visual Bar Comparison */}
        {(() => {
          const realized = Number(analytics?.realizedNetPnlUsdt ?? 0);
          const unrealized = Number(analytics?.activeUnrealizedPnlUsdt ?? 0);
          const maxAbs = Math.max(Math.abs(realized), Math.abs(unrealized), 1);
          const realizedPct = Math.min(100, Math.round((Math.abs(realized) / maxAbs) * 100));
          const unrealizedPct = Math.min(100, Math.round((Math.abs(unrealized) / maxAbs) * 100));
          return (
            <div className="mt-4 rounded-lg border border-slate-800 bg-[#0B0F17] p-3 space-y-2">
              <div className="text-[11px] font-medium text-slate-400">
                Realized Net P&amp;L vs Active Unrealized P&amp;L (USDT)
              </div>
              <div className="space-y-1.5 text-[11px]">
                <div className="flex items-center gap-2">
                  <span className="w-28 text-slate-400">Realized Net</span>
                  <div className="flex-1 h-2 rounded bg-slate-800 overflow-hidden">
                    <div
                      className={`h-full ${realized >= 0 ? 'bg-emerald-400' : 'bg-rose-400'}`}
                      style={{ width: `${realizedPct}%` }}
                    />
                  </div>
                  <span className="w-24 text-right font-mono tabular-nums text-slate-200">
                    {realized >= 0 ? '+' : ''}
                    {realized.toFixed(2)} USDT
                  </span>
                </div>
                <div className="flex items-center gap-2">
                  <span className="w-28 text-slate-400">Unrealized</span>
                  <div className="flex-1 h-2 rounded bg-slate-800 overflow-hidden">
                    <div
                      className={`h-full ${unrealized >= 0 ? 'bg-cyan-400' : 'bg-amber-400'}`}
                      style={{ width: `${unrealizedPct}%` }}
                    />
                  </div>
                  <span className="w-24 text-right font-mono tabular-nums text-slate-200">
                    {unrealized >= 0 ? '+' : ''}
                    {unrealized.toFixed(2)} USDT
                  </span>
                </div>
              </div>
            </div>
          );
        })()}
      </section>

      {/* Trade History & Activity Log */}
      <section className="rounded-xl border border-slate-800 bg-[#121824] p-5 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-800 pb-3">
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => setTab('history')}
              className={`inline-flex items-center gap-1.5 rounded-md px-3 py-1.5 text-xs font-medium ${
                tab === 'history'
                  ? 'bg-cyan-500/15 text-cyan-300 border border-cyan-500/40'
                  : 'text-slate-400 hover:text-slate-200'
              }`}
            >
              <History className="h-3.5 w-3.5" />
              Immutable Trade History ({trades.length})
            </button>
            <button
              type="button"
              onClick={() => setTab('events')}
              className={`inline-flex items-center gap-1.5 rounded-md px-3 py-1.5 text-xs font-medium ${
                tab === 'events'
                  ? 'bg-cyan-500/15 text-cyan-300 border border-cyan-500/40'
                  : 'text-slate-400 hover:text-slate-200'
              }`}
            >
              <ScrollText className="h-3.5 w-3.5" />
              Activity / Audit Log ({events.length})
            </button>
          </div>

          {tab === 'history' && (
            <div className="flex flex-wrap items-center gap-1.5">
              {TRADE_FILTERS.map((f) => (
                <button
                  key={f}
                  type="button"
                  onClick={() => {
                    setFilter(f);
                    setPage(1);
                  }}
                  className={`rounded px-2 py-1 text-[11px] font-medium border ${
                    filter === f
                      ? 'border-cyan-500/50 bg-cyan-500/15 text-cyan-200'
                      : 'border-slate-800 bg-[#0B0F17] text-slate-400 hover:text-slate-200'
                  }`}
                >
                  {f}
                </button>
              ))}
              <input
                type="text"
                aria-label="Filter by symbol"
                placeholder="Symbol (e.g. BTCUSDT)"
                value={symbolFilter}
                onChange={(e) => {
                  setSymbolFilter(e.target.value);
                  setPage(1);
                }}
                className="ml-1 rounded border border-slate-700 bg-[#0B0F17] px-2 py-1 text-[11px] text-slate-200 placeholder:text-slate-500"
              />
              <input
                type="date"
                aria-label="From date"
                value={dateFrom}
                onChange={(e) => {
                  setDateFrom(e.target.value);
                  setPage(1);
                }}
                className="rounded border border-slate-700 bg-[#0B0F17] px-2 py-1 text-[11px] text-slate-200"
              />
              <input
                type="date"
                aria-label="To date"
                value={dateTo}
                onChange={(e) => {
                  setDateTo(e.target.value);
                  setPage(1);
                }}
                className="rounded border border-slate-700 bg-[#0B0F17] px-2 py-1 text-[11px] text-slate-200"
              />
            </div>
          )}
        </div>

        {tab === 'history' ? (() => {
          const filteredTrades = trades.filter((t) => {
            if (symbolFilter.trim() && !t.symbol.toLowerCase().includes(symbolFilter.trim().toLowerCase())) {
              return false;
            }
            const day = t.startedAt.slice(0, 10);
            if (dateFrom && day < dateFrom) return false;
            if (dateTo && day > dateTo) return false;
            return true;
          });
          const totalPages = Math.max(1, Math.ceil(filteredTrades.length / PAGE_SIZE));
          const safePage = Math.min(page, totalPages);
          const pagedTrades = filteredTrades.slice((safePage - 1) * PAGE_SIZE, safePage * PAGE_SIZE);

          return filteredTrades.length === 0 ? (
            <div className="rounded-lg border border-dashed border-slate-800 bg-[#0B0F17] py-6 text-center text-xs text-slate-400">
              No completed trades match the current filters.
            </div>
          ) : (
            <div className="space-y-3">
            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead className="border-b border-slate-800 text-slate-400">
                  <tr>
                    <th className="py-2 pr-3 font-medium">Symbol</th>
                    <th className="py-2 pr-3 font-medium">Slot</th>
                    <th className="py-2 pr-3 font-medium">Level</th>
                    <th className="py-2 pr-3 font-medium">Exit Reason</th>
                    <th className="py-2 pr-3 font-medium">Buy Cost</th>
                    <th className="py-2 pr-3 font-medium">Fees (USDT)</th>
                    <th className="py-2 font-medium">Net P&amp;L (USDT)</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-800/60">
                  {pagedTrades.map((t) => (
                    <tr
                      key={t.id}
                      onClick={() => openTradeDetail(t.id)}
                      className="cursor-pointer hover:bg-slate-800/40 transition-colors"
                    >
                      <td className="py-2 pr-3 font-semibold text-slate-100">{t.symbol}</td>
                      <td className="py-2 pr-3 text-slate-300">Slot {t.slotNumber}</td>
                      <td className="py-2 pr-3 font-mono text-slate-300">L{t.currentLevelReached}</td>
                      <td className="py-2 pr-3 text-slate-300">{t.exitReason ?? '—'}</td>
                      <td className="py-2 pr-3 font-mono tabular-nums text-slate-300">
                        {Number(t.totalBuyQuoteCost).toFixed(2)}
                      </td>
                      <td className="py-2 pr-3 font-mono tabular-nums text-slate-300">
                        {Number(t.totalFeesUsdt).toFixed(4)}
                      </td>
                      <td
                        className={`py-2 font-mono font-semibold tabular-nums ${
                          Number(t.netPnlUsdt ?? 0) >= 0 ? 'text-emerald-400' : 'text-rose-400'
                        }`}
                      >
                        {t.netPnlUsdt ? Number(t.netPnlUsdt).toFixed(4) : '—'}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            {totalPages > 1 && (
              <div className="flex items-center justify-between text-xs text-slate-400 pt-1">
                <span>
                  Page {safePage} of {totalPages} ({filteredTrades.length} trades)
                </span>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    disabled={safePage <= 1}
                    onClick={() => setPage((p) => Math.max(1, p - 1))}
                    className="rounded border border-slate-700 bg-[#0B0F17] px-2.5 py-1 text-slate-300 disabled:opacity-40"
                  >
                    Prev
                  </button>
                  <button
                    type="button"
                    disabled={safePage >= totalPages}
                    onClick={() => setPage((p) => Math.min(totalPages, p + 1))}
                    className="rounded border border-slate-700 bg-[#0B0F17] px-2.5 py-1 text-slate-300 disabled:opacity-40"
                  >
                    Next
                  </button>
                </div>
              </div>
            )}
            </div>
          );
        })() : (
          <div className="space-y-1.5 max-h-72 overflow-y-auto">
            {events.map((ev) => (
              <div
                key={ev.id}
                className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-800/80 bg-[#0B0F17] px-3 py-2 text-xs"
              >
                <div className="flex items-center gap-2">
                  <span className="rounded bg-slate-800 px-1.5 py-0.5 font-mono text-[10px] text-cyan-300">
                    {ev.eventType}
                  </span>
                  <span className="text-slate-200">{ev.message}</span>
                </div>
                <span className="font-mono text-[11px] text-slate-400">{ev.createdAt}</span>
              </div>
            ))}
          </div>
        )}
      </section>

      {selectedDetail && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 p-4">
          <div className="w-full max-w-3xl max-h-[85vh] overflow-y-auto rounded-xl border border-slate-700 bg-[#121824] p-5 space-y-4">
            <div className="flex items-center justify-between border-b border-slate-800 pb-3">
              <div>
                <h3 className="text-sm font-semibold text-slate-100">
                  Trade Ledger Detail — {selectedDetail.summary.symbol} (Slot {selectedDetail.summary.slotNumber})
                </h3>
                <p className="text-xs text-slate-400">
                  Exit: {selectedDetail.summary.exitReason ?? selectedDetail.summary.status} · Weighted Avg:{' '}
                  {selectedDetail.summary.weightedAvgBuyPrice ?? '—'}
                </p>
              </div>
              <button
                type="button"
                onClick={() => setSelectedDetail(null)}
                className="rounded-lg border border-slate-700 p-1.5 text-slate-400 hover:text-slate-100"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <div className="space-y-2">
              <h4 className="text-xs font-semibold text-slate-300">Order Intents ({selectedDetail.intents.length})</h4>
              <div className="space-y-1">
                {selectedDetail.intents.map((intent) => (
                  <div
                    key={intent.id}
                    className="flex flex-wrap items-center justify-between rounded border border-slate-800 bg-[#0B0F17] px-3 py-1.5 text-xs"
                  >
                    <span className="font-mono text-cyan-300">{intent.actionType}</span>
                    <span className="font-mono text-slate-400">{intent.clientOrderId}</span>
                    <span className="text-slate-200">{intent.state}</span>
                  </div>
                ))}
              </div>
            </div>

            <div className="space-y-2">
              <h4 className="text-xs font-semibold text-slate-300">Confirmed Fills ({selectedDetail.fills.length})</h4>
              <div className="overflow-x-auto">
                <table className="w-full text-left text-xs">
                  <thead className="border-b border-slate-800 text-slate-400">
                    <tr>
                      <th className="py-1.5 pr-2">Side</th>
                      <th className="py-1.5 pr-2">Price</th>
                      <th className="py-1.5 pr-2">Qty</th>
                      <th className="py-1.5 pr-2">Quote</th>
                      <th className="py-1.5">Commission</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-800/60 font-mono">
                    {selectedDetail.fills.map((f) => (
                      <tr key={f.id}>
                        <td className="py-1.5 pr-2 text-slate-200">{f.side}</td>
                        <td className="py-1.5 pr-2 text-slate-300">{f.price}</td>
                        <td className="py-1.5 pr-2 text-slate-300">{f.quantity}</td>
                        <td className="py-1.5 pr-2 text-slate-300">{Number(f.quoteAmount).toFixed(4)}</td>
                        <td className="py-1.5 text-slate-300">
                          {f.commission} {f.commissionAsset} ({Number(f.commissionUsdtEquivalent).toFixed(4)} USDT)
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

function StatCard({ label, value }: { label: string; value: string }) {
  return (
    <div className="rounded-lg border border-slate-800 bg-[#0B0F17] p-3">
      <div className="text-[11px] text-slate-400">{label}</div>
      <div className="mt-1 text-sm font-semibold tabular-nums text-slate-100">{value}</div>
    </div>
  );
}
