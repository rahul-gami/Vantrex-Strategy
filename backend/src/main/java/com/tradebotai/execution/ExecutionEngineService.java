package com.tradebotai.execution;

import com.tradebotai.accounting.TradeAccountingService;
import com.tradebotai.config.TradeBotProperties;
import com.tradebotai.domain.enums.SlotStatus;
import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.exchange.ApiConnectionService;
import com.tradebotai.exchange.BinanceApiException;
import com.tradebotai.exchange.BinanceDtos;
import com.tradebotai.exchange.BinanceRestClient;
import com.tradebotai.monitoring.AuditEventService;
import com.tradebotai.persistence.entity.ApiConnectionEntity;
import com.tradebotai.persistence.entity.ExchangeOrderEntity;
import com.tradebotai.persistence.entity.OrderIntentEntity;
import com.tradebotai.persistence.entity.TradeEntity;
import com.tradebotai.persistence.repo.ApiConnectionRepository;
import com.tradebotai.persistence.repo.CapitalReservationRepository;
import com.tradebotai.persistence.repo.ExchangeOrderRepository;
import com.tradebotai.persistence.repo.OrderIntentRepository;
import com.tradebotai.persistence.repo.OwnerDecisionGateRepository;
import com.tradebotai.persistence.repo.TradeRepository;
import com.tradebotai.persistence.repo.TradingSlotRepository;
import com.tradebotai.scanner.ExchangeFilterValidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Section 7.3, 11.2, 11.4: Idempotent order execution with durable OrderIntent persistence
 * committed BEFORE Binance dispatch, live-safety enforcement, exchange-filter validation,
 * stepSize precision rounding, and full fill reconciliation.
 */
@Service
public class ExecutionEngineService {

    private final OrderIntentRepository orderIntentRepository;
    private final ExchangeOrderRepository exchangeOrderRepository;
    private final TradeRepository tradeRepository;
    private final TradingSlotRepository slotRepository;
    private final CapitalReservationRepository reservationRepository;
    private final ApiConnectionRepository connectionRepository;
    private final ApiConnectionService apiConnectionService;
    private final BinanceRestClient restClient;
    private final TradeAccountingService accountingService;
    private final AuditEventService auditEventService;
    private final TradeBotProperties properties;
    private final OwnerDecisionGateRepository decisionGateRepository;
    private final TransactionTemplate requiresNewTx;

    public ExecutionEngineService(
            OrderIntentRepository orderIntentRepository,
            ExchangeOrderRepository exchangeOrderRepository,
            TradeRepository tradeRepository,
            TradingSlotRepository slotRepository,
            CapitalReservationRepository reservationRepository,
            ApiConnectionRepository connectionRepository,
            ApiConnectionService apiConnectionService,
            BinanceRestClient restClient,
            TradeAccountingService accountingService,
            AuditEventService auditEventService
    ) {
        this(orderIntentRepository, exchangeOrderRepository, tradeRepository, slotRepository,
                reservationRepository, connectionRepository, apiConnectionService, restClient,
                accountingService, auditEventService, null, null, null);
    }

    @Autowired
    public ExecutionEngineService(
            OrderIntentRepository orderIntentRepository,
            ExchangeOrderRepository exchangeOrderRepository,
            TradeRepository tradeRepository,
            TradingSlotRepository slotRepository,
            CapitalReservationRepository reservationRepository,
            ApiConnectionRepository connectionRepository,
            ApiConnectionService apiConnectionService,
            BinanceRestClient restClient,
            TradeAccountingService accountingService,
            AuditEventService auditEventService,
            TradeBotProperties properties,
            OwnerDecisionGateRepository decisionGateRepository,
            PlatformTransactionManager transactionManager
    ) {
        this.orderIntentRepository = orderIntentRepository;
        this.exchangeOrderRepository = exchangeOrderRepository;
        this.tradeRepository = tradeRepository;
        this.slotRepository = slotRepository;
        this.reservationRepository = reservationRepository;
        this.connectionRepository = connectionRepository;
        this.apiConnectionService = apiConnectionService;
        this.restClient = restClient;
        this.accountingService = accountingService;
        this.auditEventService = auditEventService;
        this.properties = properties;
        this.decisionGateRepository = decisionGateRepository;
        if (transactionManager != null) {
            this.requiresNewTx = new TransactionTemplate(transactionManager);
            this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        } else {
            this.requiresNewTx = null;
        }
    }

    public OrderIntentEntity submitMarketBuy(
            TradeEntity trade,
            int level,
            BigDecimal quoteAmountUsdt,
            String idempotencyKey,
            String overrideBaseUrl
    ) {
        TradingEnvironment env = TradingEnvironment.valueOf(trade.getEnvironment());
        assertEnvironmentAllowedForExecution(env);

        BigDecimal cleanQuoteAmount = quoteAmountUsdt.setScale(8, RoundingMode.DOWN).stripTrailingZeros();

        // Phase A (Committed DB Transaction): Create & commit DISPATCHING intent before any network I/O
        IntentDispatchPrep prep = inTx(() -> {
            Optional<OrderIntentEntity> existing = orderIntentRepository.findByIdempotencyKey(idempotencyKey);
            if (existing.isPresent()) {
                return new IntentDispatchPrep(existing.get(), null, true);
            }

            OrderIntentEntity intent = new OrderIntentEntity();
            intent.setId(UUID.randomUUID());
            intent.setClientOrderId("TB-" + UUID.randomUUID().toString().replace("-", "").substring(0, 28));
            intent.setIdempotencyKey(idempotencyKey);
            intent.setTradeId(trade.getId());
            intent.setSlotNumber(trade.getSlotNumber());
            intent.setEnvironment(trade.getEnvironment());
            intent.setSymbol(trade.getSymbol());
            intent.setActionType("BUY_L" + level);
            intent.setSide("BUY");
            intent.setOrderType("MARKET");
            intent.setRequestedQuoteQty(cleanQuoteAmount);
            intent.setState("DISPATCHING");
            intent.setCreatedAt(Instant.now());
            intent.setDispatchedAt(Instant.now());
            orderIntentRepository.save(intent);

            ApiConnectionEntity conn = connectionRepository.findByEnvironment(env)
                    .orElseThrow(() -> new IllegalStateException("No API connection for " + env));
            ApiConnectionService.DecryptedCredentials creds = apiConnectionService.decryptCredentials(conn);
            return new IntentDispatchPrep(intent, new ConnCreds(conn.getAuthMethod(), creds), false);
        });

        if (prep.alreadyExisted()) {
            return prep.intent();
        }

        OrderIntentEntity intent = prep.intent();
        // Phase B (Outside DB Transaction): Validate live symbol filters & call Binance
        try {
            validateSymbolForBuy(env, overrideBaseUrl, trade.getSymbol(), cleanQuoteAmount);

            BinanceDtos.OrderResponse response = restClient.placeSpotOrder(
                    env, overrideBaseUrl, prep.conn().authMethod(),
                    prep.conn().creds().apiKey(), prep.conn().creds().secretMaterial(),
                    Map.of(
                            "symbol", trade.getSymbol(),
                            "side", "BUY",
                            "type", "MARKET",
                            "quoteOrderQty", cleanQuoteAmount.toPlainString(),
                            "newClientOrderId", intent.getClientOrderId()
                    )
            );
            BinanceDtos.OrderResponse hydrated = hydrateFillsIfMissing(
                    env, overrideBaseUrl, prep.conn(), trade.getSymbol(), response
            );
            return inTx(() -> {
                TradeEntity freshTrade = tradeRepository.findById(trade.getId()).orElse(trade);
                recordExchangeOrderAndFills(freshTrade, intent, hydrated, level);
                if (level == 1 && ("REJECTED".equals(intent.getState())
                        || "EXPIRED".equals(intent.getState())
                        || "CANCELLED".equals(intent.getState()))
                        && freshTrade.getTotalBaseAcquired().compareTo(BigDecimal.ZERO) == 0) {
                    abortTradeBeforeFill(freshTrade, "Level 1 buy ended as " + intent.getState() + " with 0 fill.");
                } else if (level > 1 && ("REJECTED".equals(intent.getState())
                        || "EXPIRED".equals(intent.getState())
                        || "CANCELLED".equals(intent.getState()))) {
                    restoreSlotActiveAfterBuyFailure(freshTrade, "Level " + level + " buy ended as " + intent.getState());
                }
                return orderIntentRepository.save(intent);
            });
        } catch (BinanceApiException ex) {
            if (ex.getCategory() == BinanceApiException.ErrorCategory.EXCHANGE_REJECTED) {
                restClient.invalidateExchangeInfoCache(env);
            }
            return inTx(() -> {
                TradeEntity freshTrade = tradeRepository.findById(trade.getId()).orElse(trade);
                handleDispatchFailure(freshTrade, intent, ex);
                if (level == 1 && "FAILED_PERMANENT".equals(intent.getState())
                        && freshTrade.getTotalBaseAcquired().compareTo(BigDecimal.ZERO) == 0) {
                    abortTradeBeforeFill(freshTrade, "Level 1 buy rejected: " + ex.getMessage());
                } else if (level > 1 && "FAILED_PERMANENT".equals(intent.getState())) {
                    restoreSlotActiveAfterBuyFailure(freshTrade, "Level " + level + " buy rejected: " + ex.getMessage());
                }
                return orderIntentRepository.save(intent);
            });
        } catch (IllegalStateException filterEx) {
            return inTx(() -> {
                TradeEntity freshTrade = tradeRepository.findById(trade.getId()).orElse(trade);
                intent.setState("FAILED_PERMANENT");
                intent.setFailureCode("EXCHANGE_FILTER_REJECTED");
                intent.setFailureReason(filterEx.getMessage());
                intent.setResolvedAt(Instant.now());
                if (level == 1 && freshTrade.getTotalBaseAcquired().compareTo(BigDecimal.ZERO) == 0) {
                    abortTradeBeforeFill(freshTrade, filterEx.getMessage());
                } else if (level > 1) {
                    restoreSlotActiveAfterBuyFailure(freshTrade, filterEx.getMessage());
                }
                return orderIntentRepository.save(intent);
            });
        }
    }

    public OrderIntentEntity submitMarketSell(
            TradeEntity trade,
            String actionType,
            String exitReason,
            BigDecimal baseQuantity,
            String idempotencyKey,
            String overrideBaseUrl
    ) {
        TradingEnvironment env = TradingEnvironment.valueOf(trade.getEnvironment());
        assertEnvironmentAllowedForExecution(env);

        IntentDispatchPrep prep = inTx(() -> {
            Optional<OrderIntentEntity> existing = orderIntentRepository.findByIdempotencyKey(idempotencyKey);
            if (existing.isPresent()) {
                return new IntentDispatchPrep(existing.get(), null, true);
            }

            OrderIntentEntity intent = new OrderIntentEntity();
            intent.setId(UUID.randomUUID());
            intent.setClientOrderId("TB-" + UUID.randomUUID().toString().replace("-", "").substring(0, 28));
            intent.setIdempotencyKey(idempotencyKey);
            intent.setTradeId(trade.getId());
            intent.setSlotNumber(trade.getSlotNumber());
            intent.setEnvironment(trade.getEnvironment());
            intent.setSymbol(trade.getSymbol());
            intent.setActionType(actionType);
            intent.setSide("SELL");
            intent.setOrderType("MARKET");
            intent.setRequestedBaseQty(baseQuantity);
            intent.setState("DISPATCHING");
            intent.setCreatedAt(Instant.now());
            intent.setDispatchedAt(Instant.now());
            orderIntentRepository.save(intent);

            ApiConnectionEntity conn = connectionRepository.findByEnvironment(env)
                    .orElseThrow(() -> new IllegalStateException("No API connection for " + env));
            ApiConnectionService.DecryptedCredentials creds = apiConnectionService.decryptCredentials(conn);
            return new IntentDispatchPrep(intent, new ConnCreds(conn.getAuthMethod(), creds), false);
        });

        if (prep.alreadyExisted()) {
            return prep.intent();
        }

        OrderIntentEntity intent = prep.intent();
        try {
            BigDecimal sellQty = alignSellQuantityToExchangeRules(
                    env, overrideBaseUrl, trade.getSymbol(), baseQuantity, trade.getWeightedAvgBuyPrice()
            );
            if (sellQty.compareTo(BigDecimal.ZERO) <= 0) {
                return inTx(() -> {
                    TradeEntity freshTrade = tradeRepository.findById(trade.getId()).orElse(trade);
                    intent.setState("FAILED_PERMANENT");
                    intent.setFailureCode("DUST_BELOW_MIN_QTY");
                    intent.setFailureReason("Remaining quantity " + baseQuantity.toPlainString()
                            + " is below exchange minQty/stepSize.");
                    intent.setResolvedAt(Instant.now());
                    if (freshTrade.getTotalBaseSold().compareTo(BigDecimal.ZERO) > 0) {
                        finalizeTradeCompleted(freshTrade, exitReason,
                                "Completed via " + exitReason + " (remaining dust below exchange minQty).");
                    }
                    return orderIntentRepository.save(intent);
                });
            }

            BinanceDtos.OrderResponse response = restClient.placeSpotOrder(
                    env, overrideBaseUrl, prep.conn().authMethod(),
                    prep.conn().creds().apiKey(), prep.conn().creds().secretMaterial(),
                    Map.of(
                            "symbol", trade.getSymbol(),
                            "side", "SELL",
                            "type", "MARKET",
                            "quantity", sellQty.stripTrailingZeros().toPlainString(),
                            "newClientOrderId", intent.getClientOrderId()
                    )
            );
            BinanceDtos.OrderResponse hydrated = hydrateFillsIfMissing(
                    env, overrideBaseUrl, prep.conn(), trade.getSymbol(), response
            );
            return inTx(() -> {
                TradeEntity freshTrade = tradeRepository.findById(trade.getId()).orElse(trade);
                intent.setRequestedBaseQty(sellQty);
                recordExchangeOrderAndFills(freshTrade, intent, hydrated, 0);
                maybeCompleteTradeAfterSell(freshTrade, exitReason, env, overrideBaseUrl);
                return orderIntentRepository.save(intent);
            });
        } catch (BinanceApiException ex) {
            if (ex.getCategory() == BinanceApiException.ErrorCategory.EXCHANGE_REJECTED) {
                restClient.invalidateExchangeInfoCache(env);
            }
            return inTx(() -> {
                TradeEntity freshTrade = tradeRepository.findById(trade.getId()).orElse(trade);
                handleDispatchFailure(freshTrade, intent, ex);
                if (ex.getBinanceCode() == -1013 && freshTrade.getTotalBaseSold().compareTo(BigDecimal.ZERO) > 0) {
                    finalizeTradeCompleted(freshTrade, exitReason,
                            "Completed via " + exitReason + " (remaining dust rejected by exchange NOTIONAL filter).");
                }
                return orderIntentRepository.save(intent);
            });
        }
    }

    /**
     * Section 11.2: Reconciles an UNKNOWN_OUTCOME / DISPATCHING / SUBMITTED order intent
     * by querying Binance via unique clientOrderId. Never places a duplicate replacement order.
     */
    public OrderIntentEntity reconcileUnknownIntent(
            OrderIntentEntity intent,
            String exitReasonIfSell,
            String overrideBaseUrl
    ) {
        TradingEnvironment env = TradingEnvironment.valueOf(intent.getEnvironment());
        ConnCreds connCreds = inTx(() -> {
            ApiConnectionEntity conn = connectionRepository.findByEnvironment(env)
                    .orElseThrow(() -> new IllegalStateException("No API connection for " + env));
            return new ConnCreds(conn.getAuthMethod(), apiConnectionService.decryptCredentials(conn));
        });

        BinanceDtos.OrderResponse queried;
        try {
            queried = restClient.queryOrderByClientOrderId(
                    env, overrideBaseUrl, connCreds.authMethod(),
                    connCreds.creds().apiKey(), connCreds.creds().secretMaterial(),
                    intent.getSymbol(), intent.getClientOrderId()
            );
        } catch (BinanceApiException ex) {
            // -2013: Order does not exist on Binance -> safe to mark FAILED_PERMANENT / CANCELLED
            if (ex.getBinanceCode() == -2013) {
                return inTx(() -> {
                    OrderIntentEntity freshIntent = orderIntentRepository.findById(intent.getId()).orElse(intent);
                    freshIntent.setState("FAILED_PERMANENT");
                    freshIntent.setFailureCode("ORDER_NOT_FOUND_ON_EXCHANGE");
                    freshIntent.setFailureReason("Binance confirmed order " + freshIntent.getClientOrderId() + " does not exist.");
                    freshIntent.setResolvedAt(Instant.now());
                    TradeEntity freshTrade = tradeRepository.findById(freshIntent.getTradeId()).orElse(null);
                    if (freshTrade != null && "BUY_L1".equals(freshIntent.getActionType())
                            && freshTrade.getTotalBaseAcquired().compareTo(BigDecimal.ZERO) == 0) {
                        abortTradeBeforeFill(freshTrade, "Level 1 order never reached Binance.");
                    }
                    return orderIntentRepository.save(freshIntent);
                });
            }
            throw ex;
        }

        BinanceDtos.OrderResponse hydrated = hydrateFillsIfMissing(env, overrideBaseUrl, connCreds, intent.getSymbol(), queried);
        int level = intent.getActionType().startsWith("BUY_L")
                ? Integer.parseInt(intent.getActionType().substring(5))
                : 0;

        return inTx(() -> {
            OrderIntentEntity freshIntent = orderIntentRepository.findById(intent.getId()).orElse(intent);
            TradeEntity trade = tradeRepository.findById(freshIntent.getTradeId())
                    .orElseThrow(() -> new IllegalStateException("Trade not found: " + freshIntent.getTradeId()));

            recordExchangeOrderAndFills(trade, freshIntent, hydrated, level);

            if ("SELL".equalsIgnoreCase(freshIntent.getSide()) && exitReasonIfSell != null) {
                maybeCompleteTradeAfterSell(trade, exitReasonIfSell, env, overrideBaseUrl);
            } else if ("BUY_L1".equals(freshIntent.getActionType())
                    && ("CANCELLED".equals(freshIntent.getState())
                    || "REJECTED".equals(freshIntent.getState())
                    || "EXPIRED".equals(freshIntent.getState()))
                    && trade.getTotalBaseAcquired().compareTo(BigDecimal.ZERO) == 0) {
                abortTradeBeforeFill(trade, "Level 1 buy closed (" + freshIntent.getState() + ") with 0 fill.");
            } else if (level > 1 && ("CANCELLED".equals(freshIntent.getState())
                    || "REJECTED".equals(freshIntent.getState())
                    || "EXPIRED".equals(freshIntent.getState()))) {
                restoreSlotActiveAfterBuyFailure(trade, "Level " + level + " buy closed (" + freshIntent.getState() + ").");
            }
            return orderIntentRepository.save(freshIntent);
        });
    }

    private void assertEnvironmentAllowedForExecution(TradingEnvironment env) {
        if (env.isLiveRealMoney()) {
            if (properties == null || properties.live() == null || !properties.live().enabled()) {
                throw new IllegalStateException(
                        "LIVE real-money order execution blocked: TRADEBOT_LIVE_ENABLED is false."
                );
            }
            if (decisionGateRepository != null) {
                long unconfirmed = decisionGateRepository.countByBlocksLiveTrueAndGateStatusNot("CONFIRMED_LIVE");
                if (unconfirmed > 0) {
                    throw new IllegalStateException(
                            "LIVE real-money order execution blocked: " + unconfirmed + " owner decision gate(s) unconfirmed."
                    );
                }
            }
        }
    }

    private void validateSymbolForBuy(
            TradingEnvironment env,
            String overrideBaseUrl,
            String symbol,
            BigDecimal quoteAmountUsdt
    ) {
        BinanceDtos.ExchangeSymbolInfo info = restClient.getCachedOrFetchSymbolInfo(env, overrideBaseUrl, symbol);
        if (!"TRADING".equalsIgnoreCase(info.status()) || !info.spotTradingAllowed()) {
            throw new IllegalStateException("Symbol " + symbol + " is not TRADING on Spot (" + info.status() + ").");
        }
        if (info.minNotional().compareTo(BigDecimal.ZERO) > 0 && quoteAmountUsdt.compareTo(info.minNotional()) < 0) {
            throw new IllegalStateException(
                    "Order notional " + quoteAmountUsdt.toPlainString() + " USDT is below minNotional "
                            + info.minNotional().toPlainString()
            );
        }
        if (info.maxNotional().compareTo(BigDecimal.ZERO) > 0 && quoteAmountUsdt.compareTo(info.maxNotional()) > 0) {
            throw new IllegalStateException(
                    "Order notional " + quoteAmountUsdt.toPlainString() + " USDT exceeds maxNotional "
                            + info.maxNotional().toPlainString()
            );
        }
    }

    private BigDecimal alignSellQuantityToExchangeRules(
            TradingEnvironment env,
            String overrideBaseUrl,
            String symbol,
            BigDecimal rawBaseQty,
            BigDecimal referencePrice
    ) {
        if (rawBaseQty == null || rawBaseQty.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        BinanceDtos.ExchangeSymbolInfo info = restClient.getCachedOrFetchSymbolInfo(env, overrideBaseUrl, symbol);
        BigDecimal step = info.marketStepSize().compareTo(BigDecimal.ZERO) > 0
                ? info.marketStepSize()
                : info.stepSize();
        BigDecimal floored = ExchangeFilterValidator.floorToStep(rawBaseQty, step);
        BigDecimal minQty = info.marketMinQty().compareTo(BigDecimal.ZERO) > 0
                ? info.marketMinQty()
                : info.minQty();
        BigDecimal maxQty = info.marketMaxQty().compareTo(BigDecimal.ZERO) > 0
                ? info.marketMaxQty()
                : info.maxQty();

        if (minQty.compareTo(BigDecimal.ZERO) > 0 && floored.compareTo(minQty) < 0) {
            return BigDecimal.ZERO;
        }
        if (maxQty.compareTo(BigDecimal.ZERO) > 0 && floored.compareTo(maxQty) > 0) {
            floored = ExchangeFilterValidator.floorToStep(maxQty, step);
        }
        if (referencePrice != null && referencePrice.compareTo(BigDecimal.ZERO) > 0
                && info.minNotional().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal estNotional = floored.multiply(referencePrice);
            if (estNotional.compareTo(info.minNotional()) < 0) {
                return BigDecimal.ZERO;
            }
        }
        return floored;
    }

    private BinanceDtos.OrderResponse hydrateFillsIfMissing(
            TradingEnvironment env,
            String overrideBaseUrl,
            ConnCreds conn,
            String symbol,
            BinanceDtos.OrderResponse response
    ) {
        if ((response.fills() != null && !response.fills().isEmpty())
                || response.executedQty() == null
                || response.executedQty().compareTo(BigDecimal.ZERO) <= 0) {
            return response;
        }
        try {
            List<BinanceDtos.AccountTrade> trades = restClient.getMyTrades(
                    env, overrideBaseUrl, conn.authMethod(),
                    conn.creds().apiKey(), conn.creds().secretMaterial(),
                    symbol, response.orderId()
            );
            List<BinanceDtos.OrderFill> fills = trades.stream()
                    .map(t -> new BinanceDtos.OrderFill(t.id(), t.price(), t.qty(), t.commission(), t.commissionAsset()))
                    .toList();
            return new BinanceDtos.OrderResponse(
                    response.symbol(), response.orderId(), response.clientOrderId(), response.transactTime(),
                    response.status(), response.side(), response.type(), response.origQty(),
                    response.executedQty(), response.cummulativeQuoteQty(), fills, response.rawJson()
            );
        } catch (Exception ex) {
            return response;
        }
    }

    private void recordExchangeOrderAndFills(
            TradeEntity trade,
            OrderIntentEntity intent,
            BinanceDtos.OrderResponse response,
            int buyLevel
    ) {
        ExchangeOrderEntity order = exchangeOrderRepository.findByOrderIntentId(intent.getId())
                .orElseGet(() -> {
                    ExchangeOrderEntity e = new ExchangeOrderEntity();
                    e.setId(UUID.randomUUID());
                    e.setOrderIntentId(intent.getId());
                    e.setTradeId(trade.getId());
                    e.setEnvironment(trade.getEnvironment());
                    e.setExchangeOrderId(response.orderId());
                    e.setClientOrderId(response.clientOrderId());
                    e.setSymbol(response.symbol());
                    e.setSide(response.side());
                    e.setOrderType(response.type());
                    return e;
                });

        order.setExchangeStatus(response.status());
        order.setOrigQty(response.origQty());
        order.setExecutedQty(response.executedQty());
        order.setCummulativeQuoteQty(response.cummulativeQuoteQty());
        if (response.executedQty().compareTo(BigDecimal.ZERO) > 0) {
            order.setAvgFillPrice(response.cummulativeQuoteQty().divide(response.executedQty(), 18, RoundingMode.HALF_UP));
        }
        order.setTransactTime(response.transactTime());
        order.setLastReconciledAt(Instant.now());
        order.setRawResponseJson(response.rawJson() != null ? response.rawJson() : "{}");
        exchangeOrderRepository.save(order);

        if (response.fills() != null && !response.fills().isEmpty()) {
            accountingService.recordConfirmedFillsAndRecompute(trade, order, response.fills(), buyLevel);
        }

        String status = response.status();
        if ("FILLED".equalsIgnoreCase(status)) {
            intent.setState("FILLED");
            intent.setResolvedAt(Instant.now());
        } else if ("PARTIALLY_FILLED".equalsIgnoreCase(status)) {
            intent.setState("PARTIALLY_FILLED");
        } else if ("CANCELED".equalsIgnoreCase(status) || "CANCELLED".equalsIgnoreCase(status)) {
            intent.setState("CANCELLED");
            intent.setResolvedAt(Instant.now());
        } else if ("REJECTED".equalsIgnoreCase(status)) {
            intent.setState("REJECTED");
            intent.setResolvedAt(Instant.now());
        } else if ("EXPIRED".equalsIgnoreCase(status)) {
            intent.setState("EXPIRED");
            intent.setResolvedAt(Instant.now());
        } else {
            intent.setState("SUBMITTED");
        }

        if ("BUY".equalsIgnoreCase(intent.getSide()) && "FILLED".equalsIgnoreCase(status)) {
            trade.setStatus("ACTIVE");
            trade.setLastEventSummary("Level " + buyLevel + " filled @ " + order.getAvgFillPrice());
            tradeRepository.save(trade);

            slotRepository.findById(trade.getSlotNumber()).ifPresent(slot -> {
                slot.setStatus(SlotStatus.ACTIVE);
                slot.setUpdatedAt(Instant.now());
                slotRepository.save(slot);
            });
        }

        auditEventService.record(
                "ORDER_" + intent.getState(),
                trade.getEnvironment(),
                trade.getId(),
                trade.getSlotNumber(),
                intent.getId(),
                UUID.randomUUID(),
                "EXECUTION",
                null,
                intent.getState(),
                intent.getActionType() + " " + trade.getSymbol() + " -> " + status
                        + " (executedQty=" + response.executedQty().toPlainString() + ")",
                "{}"
        );
    }

    private void maybeCompleteTradeAfterSell(
            TradeEntity trade,
            String exitReason,
            TradingEnvironment env,
            String overrideBaseUrl
    ) {
        BigDecimal remaining = trade.getTotalBaseAcquired().subtract(trade.getTotalBaseSold());
        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            // Check if remainder is purely unsellable dust below exchange minQty/stepSize
            BigDecimal sellableRemainder = BigDecimal.ZERO;
            try {
                sellableRemainder = alignSellQuantityToExchangeRules(
                        env, overrideBaseUrl, trade.getSymbol(), remaining, trade.getWeightedAvgBuyPrice()
                );
            } catch (Exception ignored) {
                sellableRemainder = remaining;
            }
            if (sellableRemainder.compareTo(BigDecimal.ZERO) > 0) {
                trade.setStatus("EXIT_PENDING");
                trade.setLastEventSummary("Partial sell filled; remaining qty=" + remaining.toPlainString());
                tradeRepository.save(trade);
                return;
            }
        }

        finalizeTradeCompleted(trade, exitReason, "Completed via " + exitReason + "; Net P&L="
                + (trade.getNetPnlUsdt() != null ? trade.getNetPnlUsdt().toPlainString() : "0") + " USDT");
    }

    private void finalizeTradeCompleted(TradeEntity trade, String exitReason, String summary) {
        Instant now = Instant.now();
        trade.setStatus("COMPLETED");
        trade.setExitReason(exitReason);
        if (!"DISCREPANCY".equals(trade.getReconciliationStatus())) {
            trade.setReconciliationStatus("RECONCILED");
        }
        trade.setCompletedAt(now);
        trade.setLastEventSummary(summary);
        tradeRepository.save(trade);

        reservationRepository.findByTradeId(trade.getId()).ifPresent(res -> {
            BigDecimal released = res.getTotalReservedUsdt()
                    .subtract(res.getDeployedPrincipalUsdt())
                    .subtract(res.getActualFeesUsdt())
                    .max(BigDecimal.ZERO);
            res.setReleasedUsdt(released);
            res.setStatus("RELEASED");
            res.setReleasedAt(now);
            reservationRepository.save(res);
        });

        slotRepository.findById(trade.getSlotNumber()).ifPresent(slot -> {
            slot.setStatus(SlotStatus.EMPTY);
            slot.setCurrentTradeId(null);
            slot.setBlockedReason(null);
            slot.setUpdatedAt(now);
            slotRepository.save(slot);
        });
    }

    private void restoreSlotActiveAfterBuyFailure(TradeEntity trade, String reason) {
        trade.setStatus("ACTIVE");
        trade.setLastEventSummary(reason);
        tradeRepository.save(trade);
        slotRepository.findById(trade.getSlotNumber()).ifPresent(slot -> {
            if (slot.getStatus() == SlotStatus.BUY_PENDING) {
                slot.setStatus(SlotStatus.ACTIVE);
                slot.setBlockedReason(reason);
                slot.setUpdatedAt(Instant.now());
                slotRepository.save(slot);
            }
        });
    }

    private void abortTradeBeforeFill(TradeEntity trade, String reason) {
        Instant now = Instant.now();
        trade.setStatus("ABORTED_BEFORE_FILL");
        trade.setReconciliationStatus("RECONCILED");
        trade.setCompletedAt(now);
        trade.setLastEventSummary(reason);
        tradeRepository.save(trade);

        reservationRepository.findByTradeId(trade.getId()).ifPresent(res -> {
            res.setReleasedUsdt(res.getTotalReservedUsdt());
            res.setStatus("RELEASED");
            res.setReleasedAt(now);
            reservationRepository.save(res);
        });

        slotRepository.findById(trade.getSlotNumber()).ifPresent(slot -> {
            slot.setStatus(SlotStatus.EMPTY);
            slot.setCurrentTradeId(null);
            slot.setBlockedReason(null);
            slot.setUpdatedAt(now);
            slotRepository.save(slot);
        });
    }

    private void handleDispatchFailure(TradeEntity trade, OrderIntentEntity intent, BinanceApiException ex) {
        if (ex.getCategory() == BinanceApiException.ErrorCategory.TIMEOUT_UNCERTAIN
                || ex.getCategory() == BinanceApiException.ErrorCategory.TRANSIENT_SERVER
                || ex.getCategory() == BinanceApiException.ErrorCategory.RATE_LIMIT) {
            intent.setState("UNKNOWN_OUTCOME");
            intent.setFailureCode(ex.getCategory().name());
            intent.setFailureReason("Timeout/network/rate-limit uncertainty; must query clientOrderId "
                    + intent.getClientOrderId() + " before any retry.");
        } else {
            intent.setState("FAILED_PERMANENT");
            intent.setFailureCode(ex.getCategory().name());
            intent.setFailureReason(ex.getMessage());
            intent.setResolvedAt(Instant.now());
        }

        auditEventService.record(
                "ORDER_DISPATCH_UNCERTAIN_OR_FAILED",
                trade.getEnvironment(),
                trade.getId(),
                trade.getSlotNumber(),
                intent.getId(),
                UUID.randomUUID(),
                "EXECUTION",
                "DISPATCHING",
                intent.getState(),
                intent.getFailureReason(),
                "{}"
        );
    }

    private <T> T inTx(Supplier<T> work) {
        if (requiresNewTx != null) {
            return requiresNewTx.execute(status -> work.get());
        }
        return work.get();
    }

    private record ConnCreds(com.tradebotai.domain.enums.AuthMethod authMethod,
                             ApiConnectionService.DecryptedCredentials creds) {}

    private record IntentDispatchPrep(OrderIntentEntity intent, ConnCreds conn, boolean alreadyExisted) {}
}
