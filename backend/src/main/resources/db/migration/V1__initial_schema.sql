-- Trading Bot AI Initial PostgreSQL Schema (Phase 1)
-- Preserves exact 4-level strategy constraints, 3-slot concurrency isolation,
-- immutable audit ledger, and explicit owner decision gates before Live enablement.

CREATE TABLE app_user (
    id              UUID PRIMARY KEY,
    username        VARCHAR(64) NOT NULL UNIQUE,
    password_hash   VARCHAR(128) NOT NULL,
    role            VARCHAR(32) NOT NULL DEFAULT 'OWNER',
    enabled         BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_login_at   TIMESTAMPTZ
);

CREATE TABLE bot_runtime_state (
    id                          SMALLINT PRIMARY KEY CHECK (id = 1),
    bot_enabled                 BOOLEAN NOT NULL DEFAULT FALSE,
    active_environment          VARCHAR(24) NOT NULL DEFAULT 'SPOT_TESTNET'
                                CHECK (active_environment IN ('SPOT_TESTNET', 'SPOT_DEMO', 'LIVE')),
    global_operational_state    VARCHAR(32) NOT NULL DEFAULT 'PAUSED'
                                CHECK (global_operational_state IN (
                                    'RUNNING', 'PAUSED', 'API_DISCONNECTED', 'SYNCING',
                                    'ORDER_PENDING', 'RECOVERY', 'ERROR', 'EXIT_PENDING', 'DEGRADED'
                                )),
    live_confirmed_at           TIMESTAMPTZ,
    live_confirmed_by           VARCHAR(64),
    updated_at                  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version                     BIGINT NOT NULL DEFAULT 0
);

INSERT INTO bot_runtime_state (id, bot_enabled, active_environment, global_operational_state)
VALUES (1, FALSE, 'SPOT_TESTNET', 'PAUSED');

CREATE TABLE owner_decision_gate (
    decision_key            VARCHAR(64) PRIMARY KEY,
    category                VARCHAR(32) NOT NULL,
    description             TEXT NOT NULL,
    gate_status             VARCHAR(32) NOT NULL DEFAULT 'UNCONFIRMED'
                            CHECK (gate_status IN ('UNCONFIRMED', 'CONFIRMED_DEMO_ONLY', 'CONFIRMED_LIVE')),
    configured_value_json   JSONB NOT NULL DEFAULT '{}'::jsonb,
    demo_default_json       JSONB NOT NULL DEFAULT '{}'::jsonb,
    blocks_live             BOOLEAN NOT NULL DEFAULT TRUE,
    confirmed_by            VARCHAR(64),
    confirmed_at            TIMESTAMPTZ,
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO owner_decision_gate (decision_key, category, description, gate_status, configured_value_json, demo_default_json, blocks_live) VALUES
('SPOT_ONLY', 'MARKET', 'Confirm Binance Spot trading only (no Futures/Margin)', 'CONFIRMED_DEMO_ONLY', '{"mode":"SPOT_ONLY"}'::jsonb, '{"mode":"SPOT_ONLY"}'::jsonb, TRUE),
('USDT_SYMBOL_UNIVERSE', 'MARKET', 'All eligible Spot USDT pairs vs curated allowlist', 'UNCONFIRMED', '{}'::jsonb, '{"universeMode":"ALL_SPOT_USDT","excludedSuffixes":["UP","DOWN","BULL","BEAR"]}'::jsonb, TRUE),
('MIN_24H_VOLUME_USDT', 'FILTER', 'Minimum 24h quote volume in USDT', 'UNCONFIRMED', '{}'::jsonb, '{"minQuoteVolumeUsdt":"1000000"}'::jsonb, TRUE),
('MIN_LIQUIDITY_DEPTH', 'FILTER', 'Minimum executable order-book depth threshold and formula', 'UNCONFIRMED', '{}'::jsonb, '{"depthWindowPct":"1.0","minDepthMultipleOfL4":"2.0"}'::jsonb, TRUE),
('MAX_SPREAD_PCT', 'FILTER', 'Maximum bid/ask spread percentage', 'UNCONFIRMED', '{}'::jsonb, '{"maxSpreadPct":"0.50"}'::jsonb, TRUE),
('ABNORMAL_VOLATILITY', 'FILTER', 'Abnormal volatility lookback, formula, and exclusion threshold', 'UNCONFIRMED', '{}'::jsonb, '{"maxAbs24hChangePct":"60.0","maxIntradayRangePct":"40.0"}'::jsonb, TRUE),
('RANKING_REFRESH_CADENCE', 'RANKING', 'Priority list and Top 3 refresh cadence in seconds', 'UNCONFIRMED', '{}'::jsonb, '{"refreshSeconds":5}'::jsonb, TRUE),
('TIE_BREAKING_RULE', 'RANKING', 'Deterministic tie-breaker for identical 24h percentage changes', 'UNCONFIRMED', '{}'::jsonb, '{"tieBreaker":"HIGHER_VOLUME_THEN_SYMBOL_ASC"}'::jsonb, TRUE),
('REENTRY_COOLDOWN', 'RANKING', 'Cooldown before re-entering a previously completed symbol', 'UNCONFIRMED', '{}'::jsonb, '{"cooldownMinutes":0}'::jsonb, TRUE),
('PROFIT_TARGET_BASIS', 'STRATEGY', '+5% Profit Exit basis: gross price vs net fee/slippage adjusted', 'UNCONFIRMED', '{}'::jsonb, '{"basis":"GROSS_PRICE"}'::jsonb, TRUE),
('FEE_RESERVE_SHORTFALL', 'CAPITAL', 'Handling when actual fees exceed 3x estimated fee reserve', 'UNCONFIRMED', '{}'::jsonb, '{"policy":"PAUSE_NEW_BUYS_AND_ALERT"}'::jsonb, TRUE),
('SLIPPAGE_BUFFER', 'CAPITAL', 'Separate execution/slippage reserve buffer above 40X + 3x fees', 'UNCONFIRMED', '{}'::jsonb, '{"slippageBufferPct":"0.0"}'::jsonb, TRUE),
('PARTIAL_BUY_RESIDUAL', 'EXECUTION', 'Order type and partial fill remainder/cancel/retry policy', 'UNCONFIRMED', '{}'::jsonb, '{"orderType":"MARKET","residualPolicy":"RECONCILE_ACTUAL_FILL_AND_CONTINUE_WHEN_BELOW_MIN_NOTIONAL"}'::jsonb, TRUE),
('DEPLOYMENT_LOCATION', 'OPS', 'Local Mac vs always-on cloud/server deployment and IP stability', 'UNCONFIRMED', '{}'::jsonb, '{"location":"LOCAL_MAC_DEV"}'::jsonb, TRUE),
('TECH_STACK_AND_AUTH', 'OPS', 'Confirmed Spring Boot + PostgreSQL + React/Vite stack and dashboard auth', 'CONFIRMED_DEMO_ONLY', '{"stack":"SPRING_BOOT_POSTGRES_REACT"}'::jsonb, '{"stack":"SPRING_BOOT_POSTGRES_REACT"}'::jsonb, FALSE);

CREATE TABLE api_connection (
    id                          UUID PRIMARY KEY,
    environment                 VARCHAR(24) NOT NULL UNIQUE
                                CHECK (environment IN ('SPOT_TESTNET', 'SPOT_DEMO', 'LIVE')),
    auth_method                 VARCHAR(16) NOT NULL
                                CHECK (auth_method IN ('HMAC', 'ED25519', 'RSA')),
    api_key_masked              VARCHAR(64) NOT NULL,
    encrypted_api_key           BYTEA NOT NULL,
    encrypted_secret_material   BYTEA NOT NULL,
    encryption_iv               BYTEA NOT NULL,
    key_version                 INT NOT NULL DEFAULT 1,
    status                      VARCHAR(32) NOT NULL DEFAULT 'DISCONNECTED'
                                CHECK (status IN (
                                    'DISCONNECTED', 'CONNECTING', 'CONNECTED',
                                    'AUTH_ERROR', 'PERMISSION_ERROR', 'DEGRADED'
                                )),
    permissions_json            JSONB NOT NULL DEFAULT '[]'::jsonb,
    can_read_account            BOOLEAN NOT NULL DEFAULT FALSE,
    can_trade                   BOOLEAN NOT NULL DEFAULT FALSE,
    withdrawals_disabled_safe   BOOLEAN NOT NULL DEFAULT TRUE,
    last_health_check_at        TIMESTAMPTZ,
    last_account_sync_at        TIMESTAMPTZ,
    last_error_code             VARCHAR(64),
    last_error_message          TEXT,
    created_at                  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at                  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version                     BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE strategy_config (
    id                      UUID PRIMARY KEY,
    version_number          INT NOT NULL UNIQUE,
    level1_amount_usdt      NUMERIC(36, 18) NOT NULL CHECK (level1_amount_usdt > 0),
    multiplier_l1           INT NOT NULL DEFAULT 1 CHECK (multiplier_l1 = 1),
    multiplier_l2           INT NOT NULL DEFAULT 3 CHECK (multiplier_l2 = 3),
    multiplier_l3           INT NOT NULL DEFAULT 9 CHECK (multiplier_l3 = 9),
    multiplier_l4           INT NOT NULL DEFAULT 27 CHECK (multiplier_l4 = 27),
    buy_drop_pct            NUMERIC(10, 6) NOT NULL DEFAULT 5.000000 CHECK (buy_drop_pct = 5.000000),
    profit_target_pct       NUMERIC(10, 6) NOT NULL DEFAULT 5.000000 CHECK (profit_target_pct = 5.000000),
    profit_target_basis     VARCHAR(32) NOT NULL DEFAULT 'UNCONFIRMED'
                            CHECK (profit_target_basis IN ('UNCONFIRMED', 'GROSS_PRICE', 'NET_AFTER_FEES_SLIPPAGE')),
    emergency_drop_pct      NUMERIC(10, 6) NOT NULL DEFAULT 5.000000 CHECK (emergency_drop_pct = 5.000000),
    fee_reserve_multiplier  NUMERIC(10, 4) NOT NULL DEFAULT 3.0000 CHECK (fee_reserve_multiplier = 3.0000),
    slippage_buffer_pct     NUMERIC(10, 6) NOT NULL DEFAULT 0.000000 CHECK (slippage_buffer_pct >= 0),
    is_active               BOOLEAN NOT NULL DEFAULT FALSE,
    created_by              VARCHAR(64) NOT NULL DEFAULT 'SYSTEM',
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX uq_strategy_config_single_active ON strategy_config (is_active) WHERE is_active = TRUE;

INSERT INTO strategy_config (
    id, version_number, level1_amount_usdt, profit_target_basis, is_active, created_by
) VALUES (
    '00000000-0000-0000-0000-000000000001', 1, 100.000000000000000000, 'UNCONFIRMED', TRUE, 'INITIAL_SEED'
);

CREATE TABLE trading_slot (
    slot_number         SMALLINT PRIMARY KEY CHECK (slot_number BETWEEN 1 AND 3),
    status              VARCHAR(32) NOT NULL DEFAULT 'EMPTY'
                        CHECK (status IN ('EMPTY', 'ACTIVE', 'BUY_PENDING', 'EXIT_PENDING', 'RECOVERY', 'COMPLETED')),
    current_trade_id    UUID,
    blocked_reason      TEXT,
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version             BIGINT NOT NULL DEFAULT 0
);

INSERT INTO trading_slot (slot_number, status) VALUES (1, 'EMPTY'), (2, 'EMPTY'), (3, 'EMPTY');

CREATE TABLE trade (
    id                          UUID PRIMARY KEY,
    slot_number                 SMALLINT NOT NULL REFERENCES trading_slot(slot_number),
    environment                 VARCHAR(24) NOT NULL CHECK (environment IN ('SPOT_TESTNET', 'SPOT_DEMO', 'LIVE')),
    symbol                      VARCHAR(32) NOT NULL,
    strategy_config_id          UUID NOT NULL REFERENCES strategy_config(id),
    strategy_snapshot_json      JSONB NOT NULL,
    status                      VARCHAR(32) NOT NULL
                                CHECK (status IN (
                                    'ENTERING', 'ACTIVE', 'MANUAL_EXIT_REQUESTED',
                                    'EXIT_PENDING', 'RECOVERY', 'COMPLETED', 'ABORTED_BEFORE_FILL'
                                )),
    current_level_reached       SMALLINT NOT NULL DEFAULT 0 CHECK (current_level_reached BETWEEN 0 AND 4),
    level1_fill_price           NUMERIC(36, 18),
    level2_fill_price           NUMERIC(36, 18),
    level3_fill_price           NUMERIC(36, 18),
    level4_fill_price           NUMERIC(36, 18),
    next_buy_trigger_price      NUMERIC(36, 18),
    next_buy_basis_price        NUMERIC(36, 18),
    total_buy_quote_cost        NUMERIC(36, 18) NOT NULL DEFAULT 0,
    total_base_acquired         NUMERIC(36, 18) NOT NULL DEFAULT 0,
    total_base_sold             NUMERIC(36, 18) NOT NULL DEFAULT 0,
    weighted_avg_buy_price      NUMERIC(36, 18),
    profit_exit_trigger_price   NUMERIC(36, 18),
    emergency_exit_trigger_price NUMERIC(36, 18),
    total_sell_quote_proceeds   NUMERIC(36, 18) NOT NULL DEFAULT 0,
    total_fees_usdt             NUMERIC(36, 18) NOT NULL DEFAULT 0,
    gross_pnl_usdt              NUMERIC(36, 18),
    net_pnl_usdt                NUMERIC(36, 18),
    exit_reason                 VARCHAR(32)
                                CHECK (exit_reason IS NULL OR exit_reason IN ('PROFIT_TARGET', 'EMERGENCY_EXIT', 'MANUAL_EXIT')),
    reconciliation_status       VARCHAR(32) NOT NULL DEFAULT 'PENDING'
                                CHECK (reconciliation_status IN ('PENDING', 'RECONCILED', 'AMBIGUOUS', 'DISCREPANCY')),
    last_event_summary          TEXT,
    started_at                  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at                TIMESTAMPTZ,
    version                     BIGINT NOT NULL DEFAULT 0
);

ALTER TABLE trading_slot
    ADD CONSTRAINT fk_trading_slot_current_trade
    FOREIGN KEY (current_trade_id) REFERENCES trade(id);

CREATE UNIQUE INDEX uq_active_trade_symbol
    ON trade (environment, symbol)
    WHERE completed_at IS NULL AND status <> 'ABORTED_BEFORE_FILL';

CREATE UNIQUE INDEX uq_active_trade_slot
    ON trade (slot_number)
    WHERE completed_at IS NULL AND status <> 'ABORTED_BEFORE_FILL';

CREATE INDEX idx_trade_completed_at ON trade (completed_at DESC);
CREATE INDEX idx_trade_symbol ON trade (symbol);
CREATE INDEX idx_trade_exit_reason ON trade (exit_reason);

CREATE TABLE capital_reservation (
    id                      UUID PRIMARY KEY,
    trade_id                UUID NOT NULL UNIQUE REFERENCES trade(id),
    slot_number             SMALLINT NOT NULL REFERENCES trading_slot(slot_number),
    environment             VARCHAR(24) NOT NULL,
    principal_reserved_usdt NUMERIC(36, 18) NOT NULL CHECK (principal_reserved_usdt > 0),
    fee_reserve_usdt        NUMERIC(36, 18) NOT NULL CHECK (fee_reserve_usdt >= 0),
    slippage_buffer_usdt    NUMERIC(36, 18) NOT NULL DEFAULT 0 CHECK (slippage_buffer_usdt >= 0),
    total_reserved_usdt     NUMERIC(36, 18) NOT NULL CHECK (total_reserved_usdt > 0),
    deployed_principal_usdt NUMERIC(36, 18) NOT NULL DEFAULT 0,
    actual_fees_usdt        NUMERIC(36, 18) NOT NULL DEFAULT 0,
    released_usdt           NUMERIC(36, 18) NOT NULL DEFAULT 0,
    status                  VARCHAR(32) NOT NULL DEFAULT 'RESERVED'
                            CHECK (status IN ('RESERVED', 'SHORTFALL_BLOCKED', 'RELEASING', 'RELEASED')),
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    released_at             TIMESTAMPTZ,
    version                 BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_capital_reservation_status ON capital_reservation (status);

CREATE TABLE order_intent (
    id                  UUID PRIMARY KEY,
    client_order_id     VARCHAR(36) NOT NULL UNIQUE,
    idempotency_key     VARCHAR(128) NOT NULL UNIQUE,
    trade_id            UUID NOT NULL REFERENCES trade(id),
    slot_number         SMALLINT NOT NULL REFERENCES trading_slot(slot_number),
    environment         VARCHAR(24) NOT NULL,
    symbol              VARCHAR(32) NOT NULL,
    action_type         VARCHAR(32) NOT NULL
                        CHECK (action_type IN (
                            'BUY_L1', 'BUY_L2', 'BUY_L3', 'BUY_L4',
                            'SELL_PROFIT', 'SELL_EMERGENCY', 'SELL_MANUAL'
                        )),
    side                VARCHAR(8) NOT NULL CHECK (side IN ('BUY', 'SELL')),
    order_type          VARCHAR(24) NOT NULL CHECK (order_type IN ('MARKET', 'LIMIT', 'LIMIT_IOC')),
    requested_quote_qty NUMERIC(36, 18),
    requested_base_qty  NUMERIC(36, 18),
    limit_price         NUMERIC(36, 18),
    state               VARCHAR(32) NOT NULL
                        CHECK (state IN (
                            'CREATED', 'DISPATCHING', 'SUBMITTED', 'PARTIALLY_FILLED',
                            'FILLED', 'CANCELLING', 'CANCELLED', 'REJECTED',
                            'EXPIRED', 'UNKNOWN_OUTCOME', 'FAILED_PERMANENT'
                        )),
    failure_code        VARCHAR(64),
    failure_reason      TEXT,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    dispatched_at       TIMESTAMPTZ,
    resolved_at         TIMESTAMPTZ,
    version             BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_order_intent_trade_id ON order_intent (trade_id);
CREATE INDEX idx_order_intent_state ON order_intent (state);

CREATE TABLE exchange_order (
    id                      UUID PRIMARY KEY,
    order_intent_id         UUID NOT NULL UNIQUE REFERENCES order_intent(id),
    trade_id                UUID NOT NULL REFERENCES trade(id),
    environment             VARCHAR(24) NOT NULL,
    exchange_order_id       BIGINT NOT NULL,
    client_order_id         VARCHAR(36) NOT NULL,
    symbol                  VARCHAR(32) NOT NULL,
    side                    VARCHAR(8) NOT NULL CHECK (side IN ('BUY', 'SELL')),
    order_type              VARCHAR(24) NOT NULL,
    exchange_status         VARCHAR(32) NOT NULL,
    orig_qty                NUMERIC(36, 18) NOT NULL DEFAULT 0,
    executed_qty            NUMERIC(36, 18) NOT NULL DEFAULT 0,
    cummulative_quote_qty   NUMERIC(36, 18) NOT NULL DEFAULT 0,
    avg_fill_price          NUMERIC(36, 18),
    transact_time           TIMESTAMPTZ,
    last_reconciled_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    raw_response_json       JSONB NOT NULL DEFAULT '{}'::jsonb,
    version                 BIGINT NOT NULL DEFAULT 0
);

CREATE UNIQUE INDEX uq_exchange_order_id ON exchange_order (environment, symbol, exchange_order_id);
CREATE INDEX idx_exchange_order_trade_id ON exchange_order (trade_id);

CREATE TABLE fill (
    id                          UUID PRIMARY KEY,
    exchange_order_pk           UUID NOT NULL REFERENCES exchange_order(id),
    trade_id                    UUID NOT NULL REFERENCES trade(id),
    environment                 VARCHAR(24) NOT NULL,
    binance_trade_id            BIGINT NOT NULL,
    symbol                      VARCHAR(32) NOT NULL,
    side                        VARCHAR(8) NOT NULL CHECK (side IN ('BUY', 'SELL')),
    price                       NUMERIC(36, 18) NOT NULL CHECK (price > 0),
    quantity                    NUMERIC(36, 18) NOT NULL CHECK (quantity > 0),
    quote_amount                NUMERIC(36, 18) NOT NULL CHECK (quote_amount >= 0),
    commission                  NUMERIC(36, 18) NOT NULL DEFAULT 0,
    commission_asset            VARCHAR(20) NOT NULL,
    commission_usdt_equivalent  NUMERIC(36, 18) NOT NULL DEFAULT 0,
    conversion_rate             NUMERIC(36, 18),
    conversion_source           VARCHAR(64),
    conversion_timestamp        TIMESTAMPTZ,
    is_maker                    BOOLEAN NOT NULL DEFAULT FALSE,
    fill_time                   TIMESTAMPTZ NOT NULL,
    recorded_at                 TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX uq_fill_binance_trade ON fill (environment, symbol, binance_trade_id);
CREATE INDEX idx_fill_trade_id ON fill (trade_id);

CREATE TABLE outbox_action (
    id              UUID PRIMARY KEY,
    aggregate_type  VARCHAR(32) NOT NULL,
    aggregate_id    UUID NOT NULL,
    slot_number     SMALLINT,
    action_type     VARCHAR(40) NOT NULL
                    CHECK (action_type IN (
                        'SUBMIT_ORDER', 'CANCEL_ORDER', 'RECONCILE_ORDER',
                        'COMPLETE_MANUAL_EXIT', 'RELEASE_RESERVATION'
                    )),
    payload_json    JSONB NOT NULL DEFAULT '{}'::jsonb,
    status          VARCHAR(32) NOT NULL DEFAULT 'PENDING'
                    CHECK (status IN ('PENDING', 'IN_PROGRESS', 'SUCCEEDED', 'RETRY_WAIT', 'DEAD_LETTER_BLOCKED')),
    retry_count     INT NOT NULL DEFAULT 0,
    next_retry_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_error      TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version         BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_outbox_pending ON outbox_action (status, next_retry_at);

CREATE TABLE market_snapshot (
    symbol                      VARCHAR(32) NOT NULL,
    environment                 VARCHAR(24) NOT NULL,
    last_price                  NUMERIC(36, 18),
    price_change_24h_pct        NUMERIC(16, 6),
    quote_volume_24h_usdt       NUMERIC(36, 18),
    best_bid                    NUMERIC(36, 18),
    best_ask                    NUMERIC(36, 18),
    spread_pct                  NUMERIC(16, 6),
    executable_depth_usdt       NUMERIC(36, 18),
    volatility_metric           NUMERIC(16, 6),
    exchange_status             VARCHAR(24),
    all_4_levels_filter_pass    BOOLEAN NOT NULL DEFAULT FALSE,
    eligible                    BOOLEAN NOT NULL DEFAULT FALSE,
    exclusion_reasons_json      JSONB NOT NULL DEFAULT '[]'::jsonb,
    priority_rank               INT,
    in_top3                     BOOLEAN NOT NULL DEFAULT FALSE,
    market_timestamp            TIMESTAMPTZ,
    received_at                 TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    config_version              INT NOT NULL DEFAULT 1,
    PRIMARY KEY (environment, symbol)
);

CREATE INDEX idx_market_snapshot_ranking ON market_snapshot (environment, eligible, price_change_24h_pct ASC);

CREATE TABLE eligibility_decision (
    id                      BIGSERIAL PRIMARY KEY,
    environment             VARCHAR(24) NOT NULL,
    symbol                  VARCHAR(32) NOT NULL,
    eligible                BOOLEAN NOT NULL,
    filter_results_json     JSONB NOT NULL,
    exclusion_reasons_json  JSONB NOT NULL,
    config_version          INT NOT NULL,
    evaluated_at            TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_eligibility_symbol_time ON eligibility_decision (environment, symbol, evaluated_at DESC);

CREATE TABLE trade_event (
    id                  BIGSERIAL PRIMARY KEY,
    event_type          VARCHAR(64) NOT NULL,
    environment         VARCHAR(24) NOT NULL,
    trade_id            UUID,
    slot_number         SMALLINT,
    order_intent_id     UUID,
    correlation_id      UUID NOT NULL,
    actor               VARCHAR(32) NOT NULL,
    before_state        VARCHAR(64),
    after_state         VARCHAR(64),
    message             TEXT NOT NULL,
    details_json        JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_trade_event_created ON trade_event (created_at DESC);
CREATE INDEX idx_trade_event_trade ON trade_event (trade_id, created_at DESC);
CREATE INDEX idx_trade_event_slot ON trade_event (slot_number, created_at DESC);

CREATE TABLE account_balance_snapshot (
    id                          UUID PRIMARY KEY,
    environment                 VARCHAR(24) NOT NULL,
    exchange_free_usdt          NUMERIC(36, 18) NOT NULL,
    exchange_locked_usdt        NUMERIC(36, 18) NOT NULL,
    exchange_total_usdt         NUMERIC(36, 18) NOT NULL,
    bot_reserved_usdt           NUMERIC(36, 18) NOT NULL,
    bot_active_investment_usdt  NUMERIC(36, 18) NOT NULL,
    unallocated_usdt            NUMERIC(36, 18) NOT NULL,
    external_discrepancy        BOOLEAN NOT NULL DEFAULT FALSE,
    discrepancy_message         TEXT,
    non_usdt_assets_json        JSONB NOT NULL DEFAULT '[]'::jsonb,
    observed_at                 TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_account_snapshot_env_time ON account_balance_snapshot (environment, observed_at DESC);

CREATE TABLE system_health (
    component       VARCHAR(40) PRIMARY KEY,
    status          VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN'
                    CHECK (status IN ('UP', 'DEGRADED', 'DOWN', 'UNKNOWN')),
    last_success_at TIMESTAMPTZ,
    latency_ms      BIGINT,
    error_code      VARCHAR(64),
    error_message   TEXT,
    observed_at     TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO system_health (component, status) VALUES
('DATABASE', 'UNKNOWN'),
('BINANCE_PUBLIC_REST', 'UNKNOWN'),
('BINANCE_MARKET_WS', 'UNKNOWN'),
('BINANCE_PRIVATE_REST', 'UNKNOWN'),
('BINANCE_USER_WS', 'UNKNOWN'),
('MARKET_SCANNER', 'UNKNOWN'),
('EXECUTION_WORKER', 'UNKNOWN'),
('RECOVERY_ENGINE', 'UNKNOWN');

-- Enforce append-only immutability on financial fills and audit events
CREATE OR REPLACE FUNCTION prevent_immutable_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'Rows in % are immutable and cannot be modified or deleted', TG_TABLE_NAME;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_immutable_trade_event
    BEFORE UPDATE OR DELETE ON trade_event
    FOR EACH ROW EXECUTE FUNCTION prevent_immutable_mutation();

CREATE TRIGGER trg_immutable_fill
    BEFORE UPDATE OR DELETE ON fill
    FOR EACH ROW EXECUTE FUNCTION prevent_immutable_mutation();
