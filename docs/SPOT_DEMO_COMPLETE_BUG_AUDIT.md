# TradeBotAI — Complete SPOT_DEMO Bug Audit & Remediation Tracker

**Project:** `/Users/rahulkumargami/Documents/Project/TradeBotAI`  
**Scope:** Backend (Spring Boot 3.5 / Java 25), PostgreSQL / Flyway, Binance Spot Adapter (`SPOT_DEMO`, `SPOT_TESTNET`, `LIVE`), Strategy / Execution / Manual Exit / Accounting / Recovery, Security, and Frontend (React 19 / TypeScript / Vite).  
**Strategy Invariant:** `1X / 3X / 9X / 27X` (`40X` principal + `3×` fee reserve), `5%` buy drops from actual fill price, `+5%` weighted-average profit exit, post-Level-4 `-5%` emergency exit, 3 independent slots, 6 mandatory filters, Dynamic Top 3 — **preserved unchanged**.

---

## Summary of Discovered Issues

| ID | Severity | Area | Summary | Status |
|---|---|---|---|---|
| BUG-001 | CRITICAL | Backend / Exchange | Ambiguous `BinanceApiException(..., null)` constructor call breaks compilation | To Fix |
| BUG-002 | CRITICAL | Backend / Execution | Missing `ExchangeOrderEntity` import in `ExecutionEngineService` breaks compilation | To Fix |
| BUG-003 | CRITICAL | Backend / Capital & Balance | `AccountBalanceService.getLatestOverview()` returns stale snapshot `unallocatedUsdt` without subtracting newly reserved slots in the same cycle | To Fix |
| BUG-004 | HIGH | Backend / Execution | Slot remains stuck in `BUY_PENDING` if Level 2–4 BUY fails permanently (`FAILED_PERMANENT`) | To Fix |
| BUG-005 | HIGH | Backend / Recovery | Automated `EXIT_PENDING` trades (Profit/Emergency) with failed or partial sells lack outbox/recovery fallback if sell intent fails or leaves sellable remainder | To Fix |
| BUG-006 | HIGH | Backend / Scanner & Orchestrator | Scanner failure swallowed at `debug` without updating `MARKET_DATA` health; active trade evaluation skips when scanner snapshot is stale instead of querying symbol ticker | To Fix |
| BUG-007 | HIGH | Backend / Execution | `alignSellQuantityToExchangeRules` checks `minQty`/`stepSize` but not `minNotional` before submitting MARKET SELL | To Fix |
| BUG-008 | HIGH | Security / Frontend-Backend | Login HTTP 403 on `localhost:5174` due to prior CORS allowlist (`5173` only) and stale `XSRF-TOKEN` cookie on session transitions | To Fix |
| BUG-009 | MEDIUM | Security / Logging | `SecretMaskingConverter` does not mask `secretMaterial` JSON field or `apiKey=` query parameter | To Fix |
| BUG-010 | MEDIUM | Backend / Accounting | Verify `UNAVAILABLE` non-USDT commission conversion flags `DISCREPANCY` and is never overwritten by `RECONCILED` | Verified / Test |
| BUG-011 | MEDIUM | Frontend / Slots UI | `TradingSlotsPanel` omits `tradeId`, `nextBuyBasisPrice`, `currentPrice`, and `unrealizedPnlUsdt` even though `SlotCardDto` provides them | To Fix |
| BUG-012 | MEDIUM | Frontend / History UI | `TradeHistoryAndAnalyticsPanel` lacks symbol search, date-range filters, pagination, and realized-vs-unrealized P&L chart | To Fix |
| BUG-013 | MEDIUM | Frontend / App & SSE | `App.tsx` renders duplicate stale "Phase 1" health card; SSE lacks disconnect/reconnect indicator and REST resync on reconnect | To Fix |
| BUG-014 | LOW | Security / Live Guard | Verify `TRADEBOT_LIVE_ENABLED=false` blocks LIVE order execution at both `BotControlService`, `ExecutionEngineService`, and `BinanceRestClient` | Verified / Test |

---

## Detailed Root-Cause Analysis

### BUG-001 — Ambiguous `BinanceApiException` Constructor (CRITICAL)
- **Description:** Backend fails to compile (`mvn test` / `mvn compile` fails with 2 errors).
- **Root Cause:** `BinanceRestClient.java` (lines 146 & 332) passes `null` as the 5th argument to `new BinanceApiException(...)`, which matches both `(ErrorCategory, int, int, String, Long)` and `(ErrorCategory, int, int, String, Throwable)`.
- **File & Method:** `backend/src/main/java/com/tradebotai/exchange/BinanceRestClient.java` — `getSymbolExchangeInfo()`, `placeSpotOrder()`.
- **Fix Applied:** Pass explicit `(Long) null` to resolve constructor ambiguity.
- **Verification Test:** `mvn test` compilation + `BinanceRestClientTest`.

### BUG-002 — Missing `ExchangeOrderEntity` Import (CRITICAL)
- **Description:** Backend fails to compile with 3 `cannot find symbol: class ExchangeOrderEntity` errors.
- **Root Cause:** Uncommitted refactor in `ExecutionEngineService.recordExchangeOrderAndFills` referenced `ExchangeOrderEntity` without importing `com.tradebotai.persistence.entity.ExchangeOrderEntity`.
- **File & Method:** `backend/src/main/java/com/tradebotai/execution/ExecutionEngineService.java` — `recordExchangeOrderAndFills()`.
- **Fix Applied:** Add `import com.tradebotai.persistence.entity.ExchangeOrderEntity;`.
- **Verification Test:** `mvn test` compilation + `ExecutionEngineServiceTest`.

### BUG-003 — Stale `unallocatedUsdt` Across Multi-Slot Entries in Same Cycle (CRITICAL)
- **Description:** When multiple slots are empty in the same orchestrator cycle, Slot 2 and Slot 3 check `AccountBalanceService.getLatestOverview()` which reads the last persisted `account_balance_snapshot.unallocated_usdt` rather than subtracting reservations created after that snapshot.
- **Root Cause:** `AccountBalanceService.getLatestOverview()` returned the stored snapshot column verbatim instead of recomputing `botReservedUsdt`, `botActiveInvestmentUsdt`, and `unallocatedUsdt` against live `capital_reservation` rows. Furthermore, `TradingOrchestratorService` did not refresh account balance from Binance during active cycles.
- **File & Method:** `backend/src/main/java/com/tradebotai/accounting/AccountBalanceService.java` — `getLatestOverview()`; `backend/src/main/java/com/tradebotai/execution/TradingOrchestratorService.java` — `runCycle()`.
- **Fix Applied:** Recompute `botReservedUsdt`, `botActiveInvestmentUsdt`, and `unallocatedUsdt` live from `CapitalReservationRepository` against the latest `exchangeFreeUsdt` in `getLatestOverview()`, and periodically sync balance in `TradingOrchestratorService` when connected.
- **Verification Test:** `SlotCapitalManagerTest` (multi-slot reservation exhaustion test).

### BUG-004 — Slot Stuck in `BUY_PENDING` on Level 2–4 Permanent Buy Failure (HIGH)
- **Description:** If Level 2, 3, or 4 BUY fails permanently (e.g., exchange filter rejection or permanent auth/permission error), `slot.status` remains `BUY_PENDING` indefinitely.
- **Root Cause:** `TradingOrchestratorService.evaluateSingleActiveTrade()` sets `slot.status = BUY_PENDING` before `submitMarketBuy()`. `ExecutionEngineService` only handled cleanup for `level == 1` (`abortTradeBeforeFill`), leaving Levels 2–4 stuck in `BUY_PENDING`.
- **File & Method:** `backend/src/main/java/com/tradebotai/execution/ExecutionEngineService.java` — `submitMarketBuy()`, `reconcileUnknownIntent()`.
- **Fix Applied:** When `level > 1` and the intent resolves to `FAILED_PERMANENT`, `REJECTED`, `CANCELLED`, or `EXPIRED` with 0 fill on that intent, restore `slot.status` to `SlotStatus.ACTIVE` and record the reason on `trade.lastEventSummary` / `slot.blockedReason`.
- **Verification Test:** `ExecutionEngineServiceTest` (Level 2 permanent rejection restores slot to `ACTIVE`).

### BUG-005 — Automated `EXIT_PENDING` Recovery & Partial Sell Continuation (HIGH)
- **Description:** If an automated Profit Exit or Emergency Exit sell order fails transiently/permanently or only partially fills, `trade.status` stays `EXIT_PENDING` without an automated recovery path if no `UNKNOWN_OUTCOME` intent remains.
- **Root Cause:** `TradeRecoveryService` only processed `COMPLETE_MANUAL_EXIT` outbox actions and `UNKNOWN_OUTCOME` intents; it did not re-evaluate `EXIT_PENDING` automated trades whose sell intent was `FAILED_PERMANENT` or `FILLED` with remaining sellable base quantity.
- **File & Method:** `backend/src/main/java/com/tradebotai/execution/TradeRecoveryService.java` — `recoverAndProcessOutbox()`.
- **Fix Applied:** Add recovery handling in `TradeRecoveryService` for `EXIT_PENDING` trades (non-manual) that have remaining sellable base quantity and no in-flight sell intent, using a unique per-attempt idempotency key (`SELL_PROFIT_RETRY:...` / `SELL_EMERGENCY_RETRY:...`).
- **Verification Test:** `ManualExitAndRecoveryTest` (partial sell + recovery completion).

### BUG-006 — Scanner Failure Health Tracking & Active-Trade Price Fallback (HIGH)
- **Description:** `TradingOrchestratorService` caught scanner errors at `log.debug` without updating `MARKET_DATA` health, and skipped active-trade evaluation whenever the scanner snapshot exceeded `staleMarketThresholdMs`.
- **Root Cause:** Swallowed exception in `TradingOrchestratorService.runCycle()` and strict reliance on `market_snapshot` even for active trades.
- **File & Method:** `backend/src/main/java/com/tradebotai/execution/TradingOrchestratorService.java` — `runCycle()`, `evaluateSingleActiveTrade()`.
- **Fix Applied:** Update `MARKET_DATA` `SystemHealthEntity` to `DEGRADED` on scan failure; for active trades only, if `market_snapshot` is stale, query `restClient.getSymbolPrice()` for that single symbol as a fresh price source (while still rejecting stale data for new entries per Section 4.6).
- **Verification Test:** `MarketScannerServiceTest` + `ExecutionEngineServiceTest`.

### BUG-007 — `minNotional` Validation Missing on Market Sell (HIGH)
- **Description:** Small remaining sell quantities could pass `minQty` / `stepSize` checks but be rejected by Binance `-1013 NOTIONAL` filter.
- **Root Cause:** `ExecutionEngineService.alignSellQuantityToExchangeRules()` did not check `minNotional`.
- **File & Method:** `backend/src/main/java/com/tradebotai/execution/ExecutionEngineService.java` — `alignSellQuantityToExchangeRules()`, `maybeCompleteTradeAfterSell()`.
- **Fix Applied:** Validate estimated notional against `info.minNotional()` using latest snapshot price if available; treat unsellable below-minNotional remainder after prior sells as dust completion.
- **Verification Test:** `ExecutionEngineServiceTest`.

### BUG-008 — Login HTTP 403 on `localhost:5174` & Stale CSRF Token (HIGH)
- **Description:** Frontend running on `localhost:5174` received HTTP 403 on login.
- **Root Cause:** (1) `application.yml` and `.env.example` originally only allowed `http://localhost:5173`. (2) `frontend/src/lib/api.ts` cached `XSRF-TOKEN` from `document.cookie` without refreshing on 403 when a session rotated/expired.
- **File & Method:** `backend/src/main/resources/application.yml`, `SecurityConfig.java`, `frontend/src/lib/api.ts` — `apiRequest()`.
- **Fix Applied:** Keep `5173` and `5174` (`localhost` & `127.0.0.1`) in CORS allowed origins; in `apiRequest()`, if a mutating request returns `403`, fetch a fresh `/api/v1/auth/csrf` token and retry once.
- **Verification Test:** `Phase1FoundationIntegrationTest` + `App.test.tsx`.

### BUG-009 — `SecretMaskingConverter` Missing `secretMaterial` & `apiKey=` Patterns (MEDIUM)
- **Description:** Logs containing `secretMaterial` or `apiKey=...` query params were not masked.
- **Root Cause:** Regexes in `SecretMaskingConverter` omitted `secretMaterial` and `apiKey`.
- **File & Method:** `backend/src/main/java/com/tradebotai/config/SecretMaskingConverter.java` — `mask()`.
- **Fix Applied:** Add `secretMaterial` and `apiKey` to masking regexes.
- **Verification Test:** `SecretMaskingConverterTest`.

### BUG-010 — Non-USDT Commission Conversion Discrepancy Guard (MEDIUM)
- **Description:** Ensure unavailable fee conversion (e.g., BNB fee when `BNBUSDT` price unavailable) flags `DISCREPANCY` and is never overwritten with `RECONCILED`.
- **File & Method:** `backend/src/main/java/com/tradebotai/accounting/TradeAccountingService.java`.
- **Fix Applied:** Verified existing guard + added dedicated test coverage.
- **Verification Test:** `TradeAccountingServiceTest`.

### BUG-011 — `TradingSlotsPanel` Missing Required Active Slot Fields (MEDIUM)
- **Description:** `tradeId`, `nextBuyBasisPrice`, `currentPrice`, and `unrealizedPnlUsdt` were returned by backend `SlotCardDto` but not rendered in UI.
- **File & Method:** `frontend/src/components/TradingSlotsPanel.tsx`.
- **Fix Applied:** Render all required Section 12.2 fields with accessible labels/icons.
- **Verification Test:** `App.test.tsx` / component tests + `npm run build`.

### BUG-012 — `TradeHistoryAndAnalyticsPanel` Missing Filters, Pagination & P&L Chart (MEDIUM)
- **Description:** Section 10.4 requires symbol/date filters, pagination, and a chart distinguishing realized net P&L from unrealized P&L.
- **File & Method:** `frontend/src/components/TradeHistoryAndAnalyticsPanel.tsx`.
- **Fix Applied:** Add symbol filter, date-range filters, pagination controls, and realized-vs-unrealized P&L SVG chart.
- **Verification Test:** Vitest + `npm run build`.

### BUG-013 — `App.tsx` Duplicate Phase 1 Health Card & SSE Reconnect/Resync (MEDIUM)
- **Description:** Duplicate "System Foundation Health (Phase 1)" section with stale "Phases 2–6" text; SSE lacked reconnect status and REST resync.
- **File & Method:** `frontend/src/App.tsx`.
- **Fix Applied:** Remove duplicate Phase 1 card, add SSE live/reconnecting status badge, and trigger REST resync on `EventSource.onopen` after reconnect.
- **Verification Test:** `App.test.tsx` + `npm run build`.

### BUG-014 — Backend LIVE Order Execution Enforcement (LOW / VERIFIED)
- **Description:** Verify `TRADEBOT_LIVE_ENABLED=false` blocks LIVE execution in `BotControlService`, `ExecutionEngineService`, and `BinanceRestClient` regardless of frontend state.
- **File & Method:** `BotControlService.turnBotOn()`, `ExecutionEngineService.assertEnvironmentAllowedForExecution()`, `BinanceRestClient.placeSpotOrder()`.
- **Fix Applied:** Verified multi-layer backend enforcement + add explicit unit test in `BinanceRestClientTest` / `ExecutionEngineServiceTest`.
