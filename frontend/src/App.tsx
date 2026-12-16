import { FormEvent, useEffect, useState } from 'react';
import {
  Activity,
  AlertTriangle,
  Lock,
  LogOut,
  Power,
  ShieldCheck,
} from 'lucide-react';
import { apiRequest, BotStateDto, SlotCardDto, SystemHealthSnapshot, UserSession } from './lib/api';
import { ApiConnectionPanel } from './components/ApiConnectionPanel';
import { BuildStrategyPanel } from './components/BuildStrategyPanel';
import { MarketScannerPanel } from './components/MarketScannerPanel';
import { SystemHealthAndGatesPanel } from './components/SystemHealthAndGatesPanel';
import { TradeHistoryAndAnalyticsPanel } from './components/TradeHistoryAndAnalyticsPanel';
import { TradingSlotsPanel } from './components/TradingSlotsPanel';

export function App() {
  const [user, setUser] = useState<UserSession | null>(null);
  const [authChecked, setAuthChecked] = useState(false);
  const [username, setUsername] = useState('admin');
  const [password, setPassword] = useState('');
  const [authError, setAuthError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const [health, setHealth] = useState<SystemHealthSnapshot | null>(null);
  const [healthError, setHealthError] = useState<string | null>(null);
  const [botState, setBotState] = useState<BotStateDto | null>(null);
  const [liveSlots, setLiveSlots] = useState<SlotCardDto[] | null>(null);
  const [sseConnected, setSseConnected] = useState(false);
  const [botToggleBusy, setBotToggleBusy] = useState(false);
  const [botError, setBotError] = useState<string | null>(null);

  useEffect(() => {
    void loadSession();
  }, []);

  useEffect(() => {
    if (!user || typeof EventSource === 'undefined') return;
    let wasDisconnected = false;
    const source = new EventSource('/api/v1/stream/dashboard', { withCredentials: true });
    source.onopen = () => {
      setSseConnected(true);
      if (wasDisconnected) {
        wasDisconnected = false;
        void loadSystemHealth();
      }
    };
    source.onerror = () => {
      wasDisconnected = true;
      setSseConnected(false);
    };
    source.addEventListener('dashboard-tick', (event) => {
      try {
        const data = JSON.parse((event as MessageEvent).data) as {
          botState?: BotStateDto;
          health?: SystemHealthSnapshot;
          slots?: SlotCardDto[];
        };
        if (data.botState) setBotState(data.botState);
        if (data.health) setHealth(data.health);
        if (data.slots) setLiveSlots(data.slots);
      } catch {
        // Ignore malformed tick
      }
    });
    return () => {
      source.close();
    };
  }, [user]);

  async function loadSession() {
    try {
      const me = await apiRequest<UserSession>('/api/v1/auth/me');
      setUser(me);
      await loadSystemHealth();
    } catch {
      setUser(null);
    } finally {
      setAuthChecked(true);
    }
  }

  async function loadSystemHealth() {
    try {
      setHealthError(null);
      const [snapshot, bot] = await Promise.all([
        apiRequest<SystemHealthSnapshot>('/api/v1/health/system'),
        apiRequest<BotStateDto>('/api/v1/bot'),
      ]);
      setHealth(snapshot);
      setBotState(bot);
    } catch (err) {
      const message =
        typeof err === 'object' && err !== null && 'message' in err
          ? String((err as { message: unknown }).message)
          : 'Failed to load system health';
      setHealthError(message);
    }
  }

  async function handleSwitchEnvironment(env: 'SPOT_TESTNET' | 'SPOT_DEMO') {
    setBotError(null);
    try {
      const updated = await apiRequest<BotStateDto>(`/api/v1/bot/environment/${env}`, {
        method: 'POST',
      });
      setBotState(updated);
      await loadSystemHealth();
    } catch (err) {
      const message =
        typeof err === 'object' && err !== null && 'message' in err
          ? String((err as { message: unknown }).message)
          : `Failed to switch environment to ${env}`;
      setBotError(message);
    }
  }

  async function handleToggleBot() {
    if (!botState) return;
    const turningOn = !botState.botEnabled;
    const confirmed = window.confirm(
      turningOn
        ? `Turn Bot ON in ${botState.activeEnvironment}? Automated candidate selection and 4-level Spot entries will start when gates pass.`
        : 'Turn Bot OFF? New trade entries will stop, while existing active trades continue under strategy rules.'
    );
    if (!confirmed) return;

    setBotToggleBusy(true);
    setBotError(null);
    try {
      const updated = await apiRequest<BotStateDto>(
        turningOn ? '/api/v1/bot/on' : '/api/v1/bot/off',
        { method: 'POST' }
      );
      setBotState(updated);
      await loadSystemHealth();
    } catch (err) {
      const message =
        typeof err === 'object' && err !== null && 'message' in err
          ? String((err as { message: unknown }).message)
          : 'Failed to update Bot state';
      setBotError(message);
    } finally {
      setBotToggleBusy(false);
    }
  }

  async function handleLogin(event: FormEvent) {
    event.preventDefault();
    setSubmitting(true);
    setAuthError(null);
    try {
      const session = await apiRequest<UserSession>('/api/v1/auth/login', {
        method: 'POST',
        body: JSON.stringify({ username, password }),
      });
      setUser(session);
      setPassword('');
      await loadSystemHealth();
    } catch (err) {
      const message =
        typeof err === 'object' && err !== null && 'message' in err
          ? String((err as { message: unknown }).message)
          : 'Sign-in failed';
      setAuthError(message);
    } finally {
      setSubmitting(false);
    }
  }

  async function handleLogout() {
    await apiRequest('/api/v1/auth/logout', { method: 'POST' });
    setUser(null);
    setHealth(null);
  }

  if (!authChecked) {
    return (
      <main className="min-h-screen flex items-center justify-center bg-[#0B0F17] text-slate-300">
        <div className="flex items-center gap-3 text-sm">
          <Activity className="h-4 w-4 animate-pulse text-cyan-400" />
          <span>Checking Trading Bot AI session...</span>
        </div>
      </main>
    );
  }

  if (!user) {
    return (
      <main className="min-h-screen flex items-center justify-center bg-[#0B0F17] px-4">
        <section className="w-full max-w-md rounded-xl border border-slate-800 bg-[#121824] p-6 shadow-2xl">
          <div className="flex items-center gap-3 mb-6">
            <div className="flex h-10 w-10 items-center justify-center rounded-lg bg-cyan-500/15 border border-cyan-500/30 text-cyan-400">
              <ShieldCheck className="h-5 w-5" />
            </div>
            <div>
              <h1 className="text-lg font-semibold text-slate-100">Trading Bot AI</h1>
              <p className="text-xs text-slate-400">Authenticated Spot Trading Control Center</p>
            </div>
          </div>

          <form onSubmit={handleLogin} className="space-y-4">
            <div>
              <label htmlFor="username" className="block text-xs font-medium text-slate-300 mb-1.5">
                Username
              </label>
              <input
                id="username"
                type="text"
                autoComplete="username"
                required
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                className="w-full rounded-lg border border-slate-700 bg-[#0B0F17] px-3 py-2 text-sm text-slate-100 focus:border-cyan-500 focus:outline-none"
              />
            </div>

            <div>
              <label htmlFor="password" className="block text-xs font-medium text-slate-300 mb-1.5">
                Password
              </label>
              <input
                id="password"
                type="password"
                autoComplete="current-password"
                required
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                className="w-full rounded-lg border border-slate-700 bg-[#0B0F17] px-3 py-2 text-sm text-slate-100 focus:border-cyan-500 focus:outline-none"
              />
            </div>

            {authError && (
              <div
                role="alert"
                className="flex items-center gap-2 rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-2 text-xs text-rose-300"
              >
                <AlertTriangle className="h-4 w-4 shrink-0" />
                <span>{authError}</span>
              </div>
            )}

            <button
              type="submit"
              disabled={submitting}
              className="w-full rounded-lg bg-cyan-600 px-4 py-2.5 text-sm font-medium text-white hover:bg-cyan-500 disabled:opacity-50 transition-colors"
            >
              {submitting ? 'Signing in...' : 'Sign In'}
            </button>
          </form>
        </section>
      </main>
    );
  }

  return (
    <div className="min-h-screen bg-[#0B0F17] text-slate-100">
      <header className="border-b border-slate-800 bg-[#121824]/90 backdrop-blur">
        <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-4 px-6 py-3.5">
          <div className="flex items-center gap-3">
            <span className="text-base font-semibold tracking-tight text-slate-100">Trading Bot AI</span>
            <div className="inline-flex rounded-full border border-amber-500/40 bg-amber-500/10 p-0.5 text-xs font-medium">
              {(['SPOT_TESTNET', 'SPOT_DEMO'] as const).map((env) => {
                const active = (botState?.activeEnvironment ?? health?.activeEnvironment ?? 'SPOT_TESTNET') === env;
                return (
                  <button
                    key={env}
                    type="button"
                    onClick={() => handleSwitchEnvironment(env)}
                    className={`rounded-full px-2.5 py-0.5 transition-colors ${
                      active
                        ? 'bg-amber-500/25 text-amber-200 font-semibold'
                        : 'text-amber-300/70 hover:text-amber-200'
                    }`}
                  >
                    {env}
                  </button>
                );
              })}
            </div>
            <span className="inline-flex items-center gap-1.5 rounded-full border border-slate-700 bg-slate-800/80 px-2.5 py-0.5 text-xs font-medium text-slate-300">
              <Lock className="h-3 w-3 text-slate-400" />
              Live Locked ({health?.unconfirmedLiveGateCount ?? 13} gates pending)
            </span>
          </div>

          <div className="flex items-center gap-4 text-xs">
            <button
              type="button"
              disabled={botToggleBusy || !botState}
              onClick={handleToggleBot}
              className={`inline-flex items-center gap-1.5 rounded-lg border px-3 py-1.5 font-semibold transition-colors disabled:opacity-40 ${
                botState?.botEnabled
                  ? 'border-emerald-500/50 bg-emerald-500/15 text-emerald-300 hover:bg-emerald-500/25'
                  : 'border-slate-700 bg-[#0B0F17] text-slate-200 hover:bg-slate-800'
              }`}
            >
              <Power className="h-3.5 w-3.5" />
              {botState?.botEnabled ? 'Bot: ON' : 'Bot: OFF'}
            </button>
            <span className="text-slate-400">Signed in as {user.username}</span>
            <button
              type="button"
              onClick={handleLogout}
              className="inline-flex items-center gap-1.5 rounded-md border border-slate-700 px-3 py-1.5 text-slate-200 hover:bg-slate-800"
            >
              <LogOut className="h-3.5 w-3.5" />
              Sign Out
            </button>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-7xl px-6 py-6 space-y-6">
        {botError && (
          <div role="alert" className="rounded-lg border border-rose-500/40 bg-rose-500/10 px-4 py-2.5 text-xs text-rose-200">
            {botError}
          </div>
        )}
        {healthError && (
          <div role="alert" className="rounded-lg border border-rose-500/40 bg-rose-500/10 px-4 py-2.5 text-xs text-rose-200">
            {healthError}
          </div>
        )}

        <TradingSlotsPanel
          environment={health?.activeEnvironment ?? 'SPOT_TESTNET'}
          liveSlots={liveSlots}
        />

        <BuildStrategyPanel onStrategyUpdated={loadSystemHealth} />

        <ApiConnectionPanel
          defaultEnvironment={health?.activeEnvironment ?? 'SPOT_TESTNET'}
          onSyncCompleted={loadSystemHealth}
        />

        <MarketScannerPanel environment={health?.activeEnvironment ?? 'SPOT_TESTNET'} />

        <TradeHistoryAndAnalyticsPanel environment={health?.activeEnvironment ?? 'SPOT_TESTNET'} />

        <SystemHealthAndGatesPanel health={health} />
        <div className="flex items-center justify-end text-[11px] text-slate-500">
          Real-time stream: {sseConnected ? 'LIVE (SSE connected)' : 'RECONNECTING…'}
        </div>
      </main>
    </div>
  );
}

export default App;
