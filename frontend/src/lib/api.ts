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

export interface SystemHealthSnapshot {
  overallStatus: string;
  botEnabled: boolean;
  activeEnvironment: 'SPOT_TESTNET' | 'SPOT_DEMO' | 'LIVE';
  globalOperationalState: string;
  liveReady: boolean;
  unconfirmedLiveGateCount: number;
  observedAt: string;
  components: ComponentHealth[];
}

function getCookie(name: string): string | null {
  const match = document.cookie
    .split('; ')
    .find((row) => row.startsWith(`${name}=`));
  return match ? decodeURIComponent(match.split('=')[1]) : null;
}

export async function ensureCsrfToken(): Promise<string> {
  const existing = getCookie('XSRF-TOKEN');
  if (existing) return existing;
  const res = await fetch('/api/v1/auth/csrf', { credentials: 'include' });
  if (!res.ok) {
    throw new Error('Unable to initialize CSRF protection.');
  }
  const data = (await res.json()) as { token: string };
  return getCookie('XSRF-TOKEN') ?? data.token;
}

export async function apiRequest<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? 'GET').toUpperCase();
  const headers = new Headers(init.headers ?? {});
  if (!headers.has('Content-Type') && init.body) {
    headers.set('Content-Type', 'application/json');
  }
  if (!['GET', 'HEAD', 'OPTIONS'].includes(method)) {
    const csrf = await ensureCsrfToken();
    headers.set('X-XSRF-TOKEN', csrf);
  }
  const response = await fetch(path, {
    ...init,
    credentials: 'include',
    headers,
  });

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
