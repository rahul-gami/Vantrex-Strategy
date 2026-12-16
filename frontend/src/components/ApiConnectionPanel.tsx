import { FormEvent, useCallback, useEffect, useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  KeyRound,
  Lock,
  RefreshCw,
  ShieldAlert,
  Unplug,
  Wallet,
} from 'lucide-react';
import {
  apiRequest,
  AuthMethod,
  BalanceOverviewDto,
  ConnectionsOverviewResponse,
  ConnectionStatusDto,
  ConnectionVerificationResult,
  TradingEnvironment,
} from '../lib/api';

interface ApiConnectionPanelProps {
  defaultEnvironment: TradingEnvironment;
  onSyncCompleted?: () => void;
}

function formatUsdt(value: string | undefined): string {
  if (!value) return '0.00';
  const num = Number(value);
  if (Number.isNaN(num)) return value;
  return num.toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 4 });
}

export function ApiConnectionPanel({ defaultEnvironment, onSyncCompleted }: ApiConnectionPanelProps) {
  const [selectedEnv, setSelectedEnv] = useState<TradingEnvironment>(defaultEnvironment);
  const [liveEnabled, setLiveEnabled] = useState(false);
  const [connections, setConnections] = useState<ConnectionStatusDto[]>([]);
  const [balance, setBalance] = useState<BalanceOverviewDto | null>(null);

  const [authMethod, setAuthMethod] = useState<AuthMethod>('HMAC');
  const [apiKey, setApiKey] = useState('');
  const [secretMaterial, setSecretMaterial] = useState('');

  const [loading, setLoading] = useState(true);
  const [busyAction, setBusyAction] = useState<'test' | 'save' | 'sync' | 'disconnect' | null>(null);
  const [feedback, setFeedback] = useState<{ kind: 'success' | 'error'; text: string } | null>(null);

  const loadData = useCallback(async (env: TradingEnvironment) => {
    try {
      setLoading(true);
      const [overview, bal] = await Promise.all([
        apiRequest<ConnectionsOverviewResponse>('/api/v1/connections'),
        apiRequest<BalanceOverviewDto>(`/api/v1/connections/${env}/balance`),
      ]);
      setLiveEnabled(overview.liveEnabled);
      setConnections(overview.connections);
      setBalance(bal);
    } catch (err) {
      const msg =
        typeof err === 'object' && err !== null && 'message' in err
          ? String((err as { message: unknown }).message)
          : 'Failed to load Binance connection status.';
      setFeedback({ kind: 'error', text: msg });
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadData(selectedEnv);
  }, [selectedEnv, loadData]);

  const currentConn = connections.find((c) => c.environment === selectedEnv) ?? null;
  const liveBlocked = selectedEnv === 'LIVE' && !liveEnabled;
  const updateLocked = currentConn ? !currentConn.credentialUpdateAllowed : false;

  async function handleTestConnection() {
    setBusyAction('test');
    setFeedback(null);
    try {
      const result = await apiRequest<ConnectionVerificationResult>(
        `/api/v1/connections/${selectedEnv}/test`,
        {
          method: 'POST',
          body: JSON.stringify({ authMethod, apiKey, secretMaterial }),
        }
      );
      setFeedback({
        kind: result.passed ? 'success' : 'error',
        text: result.message,
      });
    } catch (err) {
      const msg =
        typeof err === 'object' && err !== null && 'message' in err
          ? String((err as { message: unknown }).message)
          : 'Connection test failed.';
      setFeedback({ kind: 'error', text: msg });
    } finally {
      setBusyAction(null);
    }
  }

  async function handleSaveAndConnect(event: FormEvent) {
    event.preventDefault();
    setBusyAction('save');
    setFeedback(null);
    try {
      const updated = await apiRequest<ConnectionStatusDto>(`/api/v1/connections/${selectedEnv}`, {
        method: 'POST',
        body: JSON.stringify({ authMethod, apiKey, secretMaterial }),
      });
      setApiKey('');
      setSecretMaterial('');
      await loadData(selectedEnv);
      onSyncCompleted?.();
      setFeedback({
        kind: updated.status === 'CONNECTED' ? 'success' : 'error',
        text:
          updated.status === 'CONNECTED'
            ? `Connected to ${selectedEnv} (${updated.authMethod}) and synced balances.`
            : updated.lastErrorMessage ?? `Connection state: ${updated.status}`,
      });
    } catch (err) {
      const msg =
        typeof err === 'object' && err !== null && 'message' in err
          ? String((err as { message: unknown }).message)
          : 'Failed to save credentials.';
      setFeedback({ kind: 'error', text: msg });
    } finally {
      setBusyAction(null);
    }
  }

  async function handleSync() {
    setBusyAction('sync');
    setFeedback(null);
    try {
      const updated = await apiRequest<ConnectionStatusDto>(`/api/v1/connections/${selectedEnv}/sync`, {
        method: 'POST',
      });
      await loadData(selectedEnv);
      onSyncCompleted?.();
      setFeedback({
        kind: updated.status === 'CONNECTED' ? 'success' : 'error',
        text:
          updated.status === 'CONNECTED'
            ? `Account sync succeeded for ${selectedEnv}.`
            : updated.lastErrorMessage ?? `Sync returned ${updated.status}`,
      });
    } catch (err) {
      const msg =
        typeof err === 'object' && err !== null && 'message' in err
          ? String((err as { message: unknown }).message)
          : 'Account sync failed.';
      setFeedback({ kind: 'error', text: msg });
    } finally {
      setBusyAction(null);
    }
  }

  async function handleDisconnect() {
    if (!window.confirm(`Disconnect ${selectedEnv} Binance API connection?`)) {
      return;
    }
    setBusyAction('disconnect');
    setFeedback(null);
    try {
      await apiRequest<ConnectionStatusDto>(`/api/v1/connections/${selectedEnv}/disconnect`, {
        method: 'POST',
      });
      await loadData(selectedEnv);
      onSyncCompleted?.();
      setFeedback({ kind: 'success', text: `Disconnected ${selectedEnv} connection.` });
    } catch (err) {
      const msg =
        typeof err === 'object' && err !== null && 'message' in err
          ? String((err as { message: unknown }).message)
          : 'Disconnect failed.';
      setFeedback({ kind: 'error', text: msg });
    } finally {
      setBusyAction(null);
    }
  }

  return (
    <div className="space-y-6">
      {/* Account Overview (USDT Only) */}
      <section className="rounded-xl border border-slate-800 bg-[#121824] p-5">
        <div className="flex flex-wrap items-center justify-between gap-3 mb-4">
          <div className="flex items-center gap-2.5">
            <Wallet className="h-4 w-4 text-cyan-400" />
            <div>
              <h2 className="text-sm font-semibold text-slate-100">
                Account Overview — {selectedEnv} (USDT)
              </h2>
              <p className="text-xs text-slate-400">
                Reconciled exchange balances vs bot slot reservations (no double counting).
              </p>
            </div>
          </div>
          {balance?.observedAt && (
            <span className="text-[11px] font-mono text-slate-400">
              Synced: {balance.observedAt}
            </span>
          )}
        </div>

        {balance?.externalDiscrepancy && balance.discrepancyMessage && (
          <div
            role="alert"
            className="mb-4 flex items-start gap-2 rounded-lg border border-amber-500/40 bg-amber-500/10 px-3 py-2 text-xs text-amber-200"
          >
            <AlertTriangle className="h-4 w-4 shrink-0 mt-0.5 text-amber-400" />
            <span>{balance.discrepancyMessage}</span>
          </div>
        )}

        <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
          <BalanceCard label="Total Balance" value={formatUsdt(balance?.totalUsdt)} />
          <BalanceCard label="Available / Free" value={formatUsdt(balance?.availableFreeUsdt)} highlight />
          <BalanceCard label="Locked (Orders)" value={formatUsdt(balance?.lockedUsdt)} />
          <BalanceCard label="Bot Reserved" value={formatUsdt(balance?.reservedUsdt)} />
          <BalanceCard label="Active Investment" value={formatUsdt(balance?.activeTradeInvestmentUsdt)} />
          <BalanceCard label="Unallocated" value={formatUsdt(balance?.unallocatedUsdt)} />
        </div>
      </section>

      {/* Binance API Connection & Management */}
      <section className="rounded-xl border border-slate-800 bg-[#121824] p-5">
        <div className="flex flex-wrap items-center justify-between gap-4 mb-4">
          <div className="flex items-center gap-2.5">
            <KeyRound className="h-4 w-4 text-cyan-400" />
            <div>
              <h2 className="text-sm font-semibold text-slate-100">Binance API Connection &amp; Management</h2>
              <p className="text-xs text-slate-400">
                HMAC, Ed25519, and RSA signing executed server-side only; secrets are AES-GCM encrypted at rest.
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2">
            {(['SPOT_TESTNET', 'SPOT_DEMO', 'LIVE'] as TradingEnvironment[]).map((env) => (
              <button
                key={env}
                type="button"
                onClick={async () => {
                  setSelectedEnv(env);
                  setFeedback(null);
                  if (env !== 'LIVE' && !updateLocked) {
                    try {
                      await apiRequest(`/api/v1/bot/environment/${env}`, { method: 'POST' });
                      onSyncCompleted?.();
                    } catch (err) {
                      const msg =
                        typeof err === 'object' && err !== null && 'message' in err
                          ? String((err as { message: unknown }).message)
                          : `Could not switch active environment to ${env}`;
                      setFeedback({ kind: 'error', text: msg });
                    }
                  }
                }}
                className={`rounded-lg px-3 py-1.5 text-xs font-medium border transition-colors ${
                  selectedEnv === env
                    ? env === 'LIVE'
                      ? 'border-rose-500/60 bg-rose-500/15 text-rose-200'
                      : 'border-cyan-500/60 bg-cyan-500/15 text-cyan-200'
                    : 'border-slate-700 bg-[#0B0F17] text-slate-400 hover:text-slate-200'
                }`}
              >
                {env === 'LIVE' ? 'LIVE (Real Funds)' : env}
              </button>
            ))}
          </div>
        </div>

        {liveBlocked && (
          <div className="mb-4 flex items-center gap-2 rounded-lg border border-amber-500/40 bg-amber-500/10 px-3 py-2 text-xs text-amber-200">
            <Lock className="h-4 w-4 shrink-0 text-amber-400" />
            <span>
              Live trading is disabled by server configuration (`TRADEBOT_LIVE_ENABLED=false`) until Phase 9 owner approval.
            </span>
          </div>
        )}

        {updateLocked && currentConn?.credentialUpdateBlockedReason && (
          <div className="mb-4 flex items-center gap-2 rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-2 text-xs text-rose-200">
            <ShieldAlert className="h-4 w-4 shrink-0 text-rose-400" />
            <span>{currentConn.credentialUpdateBlockedReason}</span>
          </div>
        )}

        {feedback && (
          <div
            role="status"
            className={`mb-4 flex items-center gap-2 rounded-lg border px-3 py-2 text-xs ${
              feedback.kind === 'success'
                ? 'border-emerald-500/40 bg-emerald-500/10 text-emerald-200'
                : 'border-rose-500/40 bg-rose-500/10 text-rose-200'
            }`}
          >
            {feedback.kind === 'success' ? (
              <CheckCircle2 className="h-4 w-4 shrink-0 text-emerald-400" />
            ) : (
              <AlertTriangle className="h-4 w-4 shrink-0 text-rose-400" />
            )}
            <span>{feedback.text}</span>
          </div>
        )}

        {/* Current Connection Status */}
        {!loading && currentConn && (
          <div className="mb-5 grid grid-cols-1 gap-3 rounded-lg border border-slate-800 bg-[#0B0F17] p-4 sm:grid-cols-2 lg:grid-cols-4 text-xs">
            <div>
              <div className="text-slate-400">Connection Status</div>
              <div className="mt-1 font-semibold text-slate-100">{currentConn.status}</div>
              {currentConn.apiKeyMasked && (
                <div className="mt-0.5 font-mono text-[11px] text-slate-400">
                  Key: {currentConn.apiKeyMasked} ({currentConn.authMethod})
                </div>
              )}
            </div>
            <div>
              <div className="text-slate-400">Detected Permissions</div>
              <div className="mt-1 text-slate-200">
                Read: {currentConn.canReadAccount ? 'Yes' : 'No'} | Spot Trade:{' '}
                {currentConn.canTrade ? 'Yes' : 'No'}
              </div>
              <div className="mt-0.5 text-[11px] text-slate-400">
                Withdrawals Safe: {currentConn.withdrawalsDisabledSafe ? 'Yes' : 'WARNING'}
              </div>
            </div>
            <div>
              <div className="text-slate-400">Last Sync / Health</div>
              <div className="mt-1 font-mono text-[11px] text-slate-300">
                Sync: {currentConn.lastAccountSyncAt ?? 'Never'}
              </div>
              <div className="mt-0.5 font-mono text-[11px] text-slate-400">
                Check: {currentConn.lastHealthCheckAt ?? 'Never'}
              </div>
            </div>
            <div className="flex flex-wrap items-center justify-end gap-2">
              <button
                type="button"
                disabled={busyAction !== null || liveBlocked || !currentConn.apiKeyMasked}
                onClick={handleSync}
                className="inline-flex items-center gap-1.5 rounded-md border border-cyan-500/40 bg-cyan-500/10 px-3 py-1.5 text-xs font-medium text-cyan-300 hover:bg-cyan-500/20 disabled:opacity-40"
              >
                <RefreshCw className={`h-3.5 w-3.5 ${busyAction === 'sync' ? 'animate-spin' : ''}`} />
                Refresh / Sync
              </button>
              <button
                type="button"
                disabled={busyAction !== null || currentConn.status === 'DISCONNECTED'}
                onClick={handleDisconnect}
                className="inline-flex items-center gap-1.5 rounded-md border border-rose-500/40 bg-rose-500/10 px-3 py-1.5 text-xs font-medium text-rose-300 hover:bg-rose-500/20 disabled:opacity-40"
              >
                <Unplug className="h-3.5 w-3.5" />
                Disconnect
              </button>
            </div>
          </div>
        )}

        {/* Credential Update Form */}
        <form onSubmit={handleSaveAndConnect} className="space-y-4">
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <div>
              <label htmlFor="auth-method" className="block text-xs font-medium text-slate-300 mb-1.5">
                Authentication Method
              </label>
              <select
                id="auth-method"
                value={authMethod}
                onChange={(e) => setAuthMethod(e.target.value as AuthMethod)}
                disabled={liveBlocked || updateLocked}
                className="w-full rounded-lg border border-slate-700 bg-[#0B0F17] px-3 py-2 text-sm text-slate-100 focus:border-cyan-500 focus:outline-none disabled:opacity-50"
              >
                <option value="HMAC">HMAC-SHA256 (API Key + Secret Key)</option>
                <option value="ED25519">Ed25519 (Recommended — API Key + Private PEM)</option>
                <option value="RSA">RSA (API Key + RSA Private PEM)</option>
              </select>
            </div>

            <div>
              <label htmlFor="binance-api-key" className="block text-xs font-medium text-slate-300 mb-1.5">
                Binance API Key
              </label>
              <input
                id="binance-api-key"
                type="text"
                required
                value={apiKey}
                onChange={(e) => setApiKey(e.target.value)}
                disabled={liveBlocked || updateLocked}
                placeholder="Paste Binance API key"
                className="w-full rounded-lg border border-slate-700 bg-[#0B0F17] px-3 py-2 text-sm text-slate-100 focus:border-cyan-500 focus:outline-none disabled:opacity-50"
              />
            </div>
          </div>

          <div>
            <label htmlFor="binance-secret" className="block text-xs font-medium text-slate-300 mb-1.5">
              {authMethod === 'HMAC' ? 'Secret Key (masked, stored encrypted)' : 'Private Key PEM (PKCS#8 / PKCS#1)'}
            </label>
            {authMethod === 'HMAC' ? (
              <input
                id="binance-secret"
                type="password"
                required
                value={secretMaterial}
                onChange={(e) => setSecretMaterial(e.target.value)}
                disabled={liveBlocked || updateLocked}
                placeholder="Paste Binance HMAC secret key"
                className="w-full rounded-lg border border-slate-700 bg-[#0B0F17] px-3 py-2 text-sm text-slate-100 focus:border-cyan-500 focus:outline-none disabled:opacity-50"
              />
            ) : (
              <textarea
                id="binance-secret"
                rows={4}
                required
                value={secretMaterial}
                onChange={(e) => setSecretMaterial(e.target.value)}
                disabled={liveBlocked || updateLocked}
                placeholder="-----BEGIN PRIVATE KEY-----&#10;...&#10;-----END PRIVATE KEY-----"
                className="w-full rounded-lg border border-slate-700 bg-[#0B0F17] px-3 py-2 font-mono text-xs text-slate-100 focus:border-cyan-500 focus:outline-none disabled:opacity-50"
              />
            )}
          </div>

          <div className="flex flex-wrap items-center gap-3">
            <button
              type="button"
              disabled={busyAction !== null || liveBlocked || !apiKey.trim() || !secretMaterial.trim()}
              onClick={handleTestConnection}
              className="rounded-lg border border-slate-700 bg-[#0B0F17] px-4 py-2 text-xs font-medium text-slate-200 hover:bg-slate-800 disabled:opacity-40"
            >
              {busyAction === 'test' ? 'Testing...' : 'Test Connection'}
            </button>
            <button
              type="submit"
              disabled={busyAction !== null || liveBlocked || updateLocked}
              className="rounded-lg bg-cyan-600 px-4 py-2 text-xs font-medium text-white hover:bg-cyan-500 disabled:opacity-40"
            >
              {busyAction === 'save' ? 'Saving & Connecting...' : 'Save & Connect'}
            </button>
          </div>
        </form>
      </section>
    </div>
  );
}

function BalanceCard({ label, value, highlight = false }: { label: string; value: string; highlight?: boolean }) {
  return (
    <div className="rounded-lg border border-slate-800 bg-[#0B0F17] p-3">
      <div className="text-[11px] text-slate-400">{label}</div>
      <div className={`mt-1 text-sm font-semibold tabular-nums ${highlight ? 'text-cyan-300' : 'text-slate-100'}`}>
        {value} <span className="text-[11px] font-normal text-slate-400">USDT</span>
      </div>
    </div>
  );
}
