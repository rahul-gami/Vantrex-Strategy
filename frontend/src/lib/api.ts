export interface ApiErrorPayload {
  code: string;
  message: string;
  timestamp?: string;
}

export interface UserSession {
  username: string;
  role: string;
  lastLoginAt: string | null;
}

export interface ComponentHealth {
  component: string;
  status: 'UP' | 'DEGRADED' | 'DOWN' | 'UNKNOWN';
  lastSuccessAt: string | null;
  latencyMs: number | null;
  errorCode: string | null;
  errorMessage: string | null;
  observedAt: string;
}

export type TradingEnvironment = 'SPOT_TESTNET' | 'SPOT_DEMO' | 'LIVE';
export type AuthMethod = 'HMAC' | 'ED25519' | 'RSA';

export interface SystemHealthSnapshot {
  overallStatus: string;
  botEnabled: boolean;
  activeEnvironment: TradingEnvironment;
  globalOperationalState: string;
  liveReady: boolean;
  unconfirmedLiveGateCount: number;
  observedAt: string;
  components: ComponentHealth[];
}

export interface ConnectionStatusDto {
  environment: TradingEnvironment;
  authMethod: AuthMethod | null;
  apiKeyMasked: string | null;
  status: 'DISCONNECTED' | 'CONNECTING' | 'CONNECTED' | 'AUTH_ERROR' | 'PERMISSION_ERROR' | 'DEGRADED';
  permissions: string[];
  canReadAccount: boolean;
  canTrade: boolean;
  withdrawalsDisabledSafe: boolean;
  lastHealthCheckAt: string | null;
  lastAccountSyncAt: string | null;
  lastErrorCode: string | null;
  lastErrorMessage: string | null;
  credentialUpdateAllowed: boolean;
  credentialUpdateBlockedReason: string | null;
}

export interface ConnectionsOverviewResponse {
  liveEnabled: boolean;
  connections: ConnectionStatusDto[];
}

export interface ConnectionVerificationResult {
  passed: boolean;
  canReadAccount: boolean;
  canTrade: boolean;
  withdrawalsDisabledSafe: boolean;
  permissions: string[];
  message: string;
}

export interface BalanceOverviewDto {
  environment: TradingEnvironment;
  totalUsdt: string;
  availableFreeUsdt: string;
  lockedUsdt: string;
  reservedUsdt: string;
  activeTradeInvestmentUsdt: string;
  unallocatedUsdt: string;
  externalDiscrepancy: boolean;
  discrepancyMessage: string | null;
  observedAt: string | null;
}

export interface MarketSnapshotDto {
  symbol: string;
  lastPrice: string | null;
  priceChange24hPct: string | null;
  quoteVolume24hUsdt: string | null;
  bestBid: string | null;
  bestAsk: string | null;
  spreadPct: string | null;
  executableDepthUsdt: string | null;
  volatilityMetric: string | null;
  exchangeStatus: string | null;
  all4LevelsFilterPass: boolean;
  eligible: boolean;
  exclusionReasons: string[];
  priorityRank: number | null;
  inTop3: boolean;
  receivedAt: string;
}

export interface MarketViewResponse {
  environment: TradingEnvironment;
  totalScanned: number;
  eligibleCount: number;
  top3: MarketSnapshotDto[];
  eligibleList: MarketSnapshotDto[];
  excludedSample: MarketSnapshotDto[];
}

export interface ScanSummary {
  environment: TradingEnvironment;
  evaluatedCount: number;
  eligibleCount: number;
  top3Count: number;
  scannedAt: string;
}

export interface StrategyViewDto {
  id: string;
  versionNumber: number;
  level1AmountUsdt: string;
  level2AmountUsdt: string;
  level3AmountUsdt: string;
  level4AmountUsdt: string;
  totalPrincipal40xUsdt: string;
  estimatedCycleFeesUsdt: string;
  feeReserve3xUsdt: string;
  totalRequiredReservationUsdt: string;
  profitTargetBasis: string;
  editAllowed: boolean;
  editBlockedReason: string | null;
  createdAt: string;
}

export interface BotStateDto {
  botEnabled: boolean;
  activeEnvironment: TradingEnvironment;
  globalOperationalState: string;
  updatedAt: string;
}

export interface SlotCardDto {
  slotNumber: number;
  status: 'EMPTY' | 'ACTIVE' | 'BUY_PENDING' | 'EXIT_PENDING' | 'RECOVERY' | 'COMPLETED';
  tradeId: string | null;
  symbol: string | null;
  currentLevelReached: number;
  nextBuyTriggerPrice: string | null;
  nextBuyBasisPrice: string | null;
  weightedAvgBuyPrice: string | null;
  deployedInvestmentUsdt: string;
  reservedUsdt: string;
  currentPrice: string | null;
  unrealizedPnlUsdt: string | null;
  blockedReason: string | null;
  lastEventSummary: string | null;
  updatedAt: string;
}

export interface TradeSummaryDto {
  id: string;
  slotNumber: number;
  environment: TradingEnvironment;
  symbol: string;
  status: string;
  currentLevelReached: number;
  totalBuyQuoteCost: string;
  totalBaseAcquired: string;
  weightedAvgBuyPrice: string | null;
  totalSellQuoteProceeds: string;
  totalFeesUsdt: string;
  grossPnlUsdt: string | null;
  netPnlUsdt: string | null;
  exitReason: string | null;
  startedAt: string;
  completedAt: string | null;
}

export interface PnlAnalyticsDto {
  environment: TradingEnvironment;
  completedTradesCount: number;
  winsCount: number;
  lossesCount: number;
  realizedNetPnlUsdt: string;
  activeUnrealizedPnlUsdt: string;
  totalRealizedFeesUsdt: string;
}

export interface TradeEventDto {
  id: number;
  eventType: string;
  environment: string;
  tradeId: string | null;
  slotNumber: number | null;
  actor: string;
  afterState: string | null;
  message: string;
  createdAt: string;
}

export interface ManualExitResultDto {
  slotNumber: number;
  tradeId: string;
  symbol: string;
  status: string;
  message: string;
}

export interface OrderIntentDto {
  id: string;
  clientOrderId: string;
  actionType: string;
  side: string;
  state: string;
  requestedQuoteQty: string | null;
  requestedBaseQty: string | null;
  createdAt: string;
}

export interface FillDto {
  id: string;
  binanceTradeId: number;
  side: string;
  price: string;
  quantity: string;
  quoteAmount: string;
  commission: string;
  commissionAsset: string;
  commissionUsdtEquivalent: string;
  fillTime: string;
}

export interface TradeDetailDto {
  summary: TradeSummaryDto;
  intents: OrderIntentDto[];
  fills: FillDto[];
}

export interface OwnerDecisionGateDto {
  decisionKey: string;
  category: string;
  description: string;
  gateStatus: 'UNCONFIRMED' | 'CONFIRMED_DEMO_ONLY' | 'CONFIRMED_LIVE';
  configuredValueJson: string;
  demoDefaultJson: string;
  blocksLive: boolean;
  confirmedBy: string | null;
  confirmedAt: string | null;
}

function getCookie(name: string): string | null {
  const match = document.cookie
    .split('; ')
    .find((row) => row.startsWith(`${name}=`));
  return match ? decodeURIComponent(match.split('=')[1]) : null;
}

export async function ensureCsrfToken(forceRefresh = false): Promise<string> {
  if (!forceRefresh) {
    const existing = getCookie('XSRF-TOKEN');
    if (existing) return existing;
  }
  const res = await fetch('/api/v1/auth/csrf', { credentials: 'include' });
  if (!res.ok) {
    throw new Error('Unable to initialize CSRF protection.');
  }
  const data = (await res.json()) as { token: string };
  return getCookie('XSRF-TOKEN') ?? data.token;
}

export async function apiRequest<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? 'GET').toUpperCase();
  const isMutating = !['GET', 'HEAD', 'OPTIONS'].includes(method);
  const doFetch = async (forceCsrfRefresh: boolean): Promise<Response> => {
    const headers = new Headers(init.headers ?? {});
    if (!headers.has('Content-Type') && init.body) {
      headers.set('Content-Type', 'application/json');
    }
    if (isMutating) {
      const csrf = await ensureCsrfToken(forceCsrfRefresh);
      headers.set('X-XSRF-TOKEN', csrf);
    }
    return fetch(path, {
      ...init,
      credentials: 'include',
      headers,
    });
  };

  let response = await doFetch(false);
  if (response.status === 403 && isMutating) {
    response = await doFetch(true);
  }

  if (!response.ok) {
    let payload: ApiErrorPayload = {
      code: `HTTP_${response.status}`,
      message: `Request failed with status ${response.status}`,
    };
    try {
      payload = (await response.json()) as ApiErrorPayload;
    } catch {
      // Keep fallback message
    }
    throw payload;
  }

  return (await response.json()) as T;
}
