# Trading Bot AI

Unified, persistent Binance Spot automated trading platform implementing the exact four-level averaging strategy (`1X / 3X / 9X / 27X`, `5%` buy drops, `+5%` weighted-average profit exit, post-Level-4 `-5%` emergency exit) across three independent active trading slots.

> **Safety Notice:** Live real-money trading is disabled (`TRADEBOT_LIVE_ENABLED=false`) and gated behind explicit owner decision gates (`owner_decision_gate` table) until Live Readiness approval.

## Architecture Overview
- **Backend (`backend/`)**: Java 25 LTS, Spring Boot 3.5, Spring Security (session + CSRF + rate limiting), Flyway + PostgreSQL 17, AES-256-GCM credential encryption at rest.
  - `FourLevelStrategyEngine`: Pure, deterministic `BigDecimal` implementation of the 1X/3X/9X/27X averaging and exit rules.
  - `MarketScannerService`: Continuous Binance Spot USDT scanner, 6 mandatory filters, 24h decline ranking, and Dynamic Top 3.
  - `SlotCapitalManager` & `UpdateLockService`: 3 independent slots, full `40X + 3x fee reserve` capital reservation, and strict edit/credential update locks (Bot OFF + all 3 slots EMPTY).
  - `ExecutionEngineService` & `TradeAccountingService`: Durable `OrderIntent` persistence before dispatch, idempotency keys, no duplicate orders on timeout, ledger-based fills/fees/P&L.
  - `TradingOrchestratorService`: Scheduled scan + active-trade evaluation (even while Bot OFF) + Top 3 entry allocation when Bot ON.
  - `ManualExitService` & `TradeRecoveryService`: Idempotent per-slot Manual Exit with cancel/fill race reconciliation, persistent `OutboxAction` retry queue, and startup recovery.
  - `DashboardStreamController`: Real-time Server-Sent Events (`/api/v1/stream/dashboard`).
- **Frontend (`frontend/`)**: React 19, TypeScript, Vite, Tailwind CSS dark trading terminal.

## Prerequisites
- Java 25 LTS & Maven 3.10+
- PostgreSQL 17
- Node.js 24+ & npm 11+

## Local Setup (Demo/Testnet Only)
1. Copy `.env.example` to `.env` and fill in local credentials and a 32-byte Base64 master key (`openssl rand -base64 32`).
2. Ensure PostgreSQL 17 is running with databases `tradebotai` and `tradebotai_test`.
3. Start backend:
   ```bash
   set -a && source .env && set +a
   mvn -f backend/pom.xml spring-boot:run
   ```
4. Start frontend:
   ```bash
   npm --prefix frontend install
   npm --prefix frontend run dev
   ```

## Binance API Connection & Security Guide
- **Supported Auth Methods**: `HMAC`, `ED25519` (preferred), and `RSA`.
- **Restricted API Keys**: Enable **Read Info** and **Spot & Margin Trading** only. **Never enable Withdrawals.**
- **IP Allowlisting**: Recommended for stable cloud/server deployments; local development networks with dynamic IPs may omit IP restriction on Spot Testnet.
- **Update Lock**: API credentials and Build Strategy (`X`) can only be modified when **Bot is OFF** AND **all 3 slots are EMPTY**.

## Automated Tests
- **Backend**:
  ```bash
  cd backend && mvn test
  ```
- **Frontend**:
  ```bash
  cd frontend && npm test -- --run && npm run build
  ```

## Recovery & Operations Runbook
- **Application Restart**: `TradeRecoveryService` runs automatically on `ApplicationReadyEvent`, enters `SYNCING`, reconciles all `DISPATCHING`/`UNKNOWN_OUTCOME`/`SUBMITTED`/`PARTIALLY_FILLED` order intents against Binance by `clientOrderId`, and resumes any `EXIT_PENDING` / `MANUAL_EXIT_REQUESTED` trades.
- **Network / Binance Outage**: Orders in uncertain states are never duplicated; they remain `UNKNOWN_OUTCOME` or `EXIT_PENDING` and are retried by `OutboxAction` with bounded exponential backoff + jitter.
- **Database Backup & Restore**: Use `pg_dump` for periodic snapshots of `tradebotai` and verify restoration into a staging DB before Live use.

## Live Readiness Checklist (Required Before `TRADEBOT_LIVE_ENABLED=true`)
1. Review and confirm all `UNCONFIRMED` rows in `owner_decision_gate` (via `/api/v1/decision-gates` or Dashboard):
   - `USDT_SYMBOL_UNIVERSE`, `MIN_24H_VOLUME_USDT`, `MIN_LIQUIDITY_DEPTH`, `MAX_SPREAD_PCT`, `ABNORMAL_VOLATILITY`
   - `RANKING_REFRESH_CADENCE`, `TIE_BREAKING_RULE`, `REENTRY_COOLDOWN`
   - `PROFIT_TARGET_BASIS` (gross vs net/fee-aware), `FEE_RESERVE_SHORTFALL`, `SLIPPAGE_BUFFER`, `PARTIAL_BUY_RESIDUAL`, `DEPLOYMENT_LOCATION`
2. Verify Live API key has Spot trading enabled, **Withdrawals disabled**, and IP allowlist configured.
3. Keep `TRADEBOT_LIVE_ENABLED=false` until all acceptance tests pass in Spot Testnet/Demo and owner explicitly approves Live enablement.
