package com.tradebotai.execution;

import com.tradebotai.accounting.TradeAccountingService;
import com.tradebotai.domain.enums.SlotStatus;
import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.exchange.ApiConnectionService;
import com.tradebotai.exchange.BinanceApiException;
import com.tradebotai.exchange.BinanceDtos;
import com.tradebotai.exchange.BinanceRestClient;
import com.tradebotai.monitoring.AuditEventService;
import com.tradebotai.persistence.entity.ApiConnectionEntity;
import com.tradebotai.persistence.entity.CapitalReservationEntity;
import com.tradebotai.persistence.entity.ExchangeOrderEntity;
import com.tradebotai.persistence.entity.OrderIntentEntity;
import com.tradebotai.persistence.entity.TradeEntity;
import com.tradebotai.persistence.entity.TradingSlotEntity;
import com.tradebotai.persistence.repo.ApiConnectionRepository;
import com.tradebotai.persistence.repo.CapitalReservationRepository;
import com.tradebotai.persistence.repo.ExchangeOrderRepository;
import com.tradebotai.persistence.repo.OrderIntentRepository;
import com.tradebotai.persistence.repo.TradeRepository;
import com.tradebotai.persistence.repo.TradingSlotRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Section 7.3, 11.2, 11.4: Idempotent order execution with durable OrderIntent persistence
 * before Binance dispatch, no duplicate replacement orders on timeout, and full reconciliation.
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
    }

    @Transactional
    public OrderIntentEntity submitMarketBuy(
            TradeEntity trade,
            int level,
            BigDecimal quoteAmountUsdt,
            String idempotencyKey,
            String overrideBaseUrl
    ) {
        Optional<OrderIntentEntity> existing = orderIntentRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return existing.get();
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
        intent.setRequestedQuoteQty(quoteAmountUsdt);
        intent.setState("CREATED");
        intent.setCreatedAt(Instant.now());
        orderIntentRepository.save(intent);

        TradingEnvironment env = TradingEnvironment.valueOf(trade.getEnvironment());
        ApiConnectionEntity conn = connectionRepository.findByEnvironment(env)
                .orElseThrow(() -> new IllegalStateException("No API connection for " + env));
        ApiConnectionService.DecryptedCredentials creds = apiConnectionService.decryptCredentials(conn);

        intent.setState("DISPATCHING");
        intent.setDispatchedAt(Instant.now());
        orderIntentRepository.save(intent);

        try {
            BinanceDtos.OrderResponse response = restClient.placeSpotOrder(
                    env, overrideBaseUrl, conn.getAuthMethod(), creds.apiKey(), creds.secretMaterial(),
                    java.util.Map.of(
                            "symbol", trade.getSymbol(),
                            "side", "BUY",
                            "type", "MARKET",
                            "quoteOrderQty", quoteAmountUsdt.toPlainString(),
                            "newClientOrderId", intent.getClientOrderId()
                    )
            );
            recordExchangeOrderAndFills(trade, intent, response, level);
        } catch (BinanceApiException ex) {
            handleDispatchFailure(trade, intent, ex);
        }
        return orderIntentRepository.save(intent);
    }

    @Transactional
    public OrderIntentEntity submitMarketSell(
            TradeEntity trade,
            String actionType,
            String exitReason,
            BigDecimal baseQuantity,
            String idempotencyKey,
            String overrideBaseUrl
    ) {
        Optional<OrderIntentEntity> existing = orderIntentRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return existing.get();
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
        intent.setState("CREATED");
        intent.setCreatedAt(Instant.now());
        orderIntentRepository.save(intent);

        TradingEnvironment env = TradingEnvironment.valueOf(trade.getEnvironment());
        ApiConnectionEntity conn = connectionRepository.findByEnvironment(env)
                .orElseThrow(() -> new IllegalStateException("No API connection for " + env));
        ApiConnectionService.DecryptedCredentials creds = apiConnectionService.decryptCredentials(conn);

        intent.setState("DISPATCHING");
        intent.setDispatchedAt(Instant.now());
        orderIntentRepository.save(intent);

        try {
            BinanceDtos.OrderResponse response = restClient.placeSpotOrder(
                    env, overrideBaseUrl, conn.getAuthMethod(), creds.apiKey(), creds.secretMaterial(),
                    java.util.Map.of(
                            "symbol", trade.getSymbol(),
                            "side", "SELL",
                            "type", "MARKET",
                            "quantity", baseQuantity.toPlainString(),
                            "newClientOrderId", intent.getClientOrderId()
                    )
            );
            recordExchangeOrderAndFills(trade, intent, response, 0);
            maybeCompleteTradeAfterSell(trade, exitReason);
        } catch (BinanceApiException ex) {
            handleDispatchFailure(trade, intent, ex);
        }
        return orderIntentRepository.save(intent);
    }

    /**
     * Section 11.2: Reconciles an UNKNOWN_OUTCOME order intent by querying Binance via unique clientOrderId.
     * Never places a duplicate replacement order.
     */
    @Transactional
    public OrderIntentEntity reconcileUnknownIntent(OrderIntentEntity intent, String exitReasonIfSell, String overrideBaseUrl) {
        TradingEnvironment env = TradingEnvironment.valueOf(intent.getEnvironment());
        ApiConnectionEntity conn = connectionRepository.findByEnvironment(env)
                .orElseThrow(() -> new IllegalStateException("No API connection for " + env));
        ApiConnectionService.DecryptedCredentials creds = apiConnectionService.decryptCredentials(conn);

        BinanceDtos.OrderResponse queried = restClient.queryOrderByClientOrderId(
                env, overrideBaseUrl, conn.getAuthMethod(), creds.apiKey(), creds.secretMaterial(),
                intent.getSymbol(), intent.getClientOrderId()
        );
        TradeEntity trade = tradeRepository.findById(intent.getTradeId())
                .orElseThrow(() -> new IllegalStateException("Trade not found: " + intent.getTradeId()));

        List<BinanceDtos.OrderFill> fills = queried.fills();
        if (fills == null || fills.isEmpty()) {
            List<BinanceDtos.AccountTrade> trades = restClient.getMyTrades(
                    env, overrideBaseUrl, conn.getAuthMethod(), creds.apiKey(), creds.secretMaterial(),
                    intent.getSymbol(), queried.orderId()
            );
            fills = trades.stream()
                    .map(t -> new BinanceDtos.OrderFill(t.id(), t.price(), t.qty(), t.commission(), t.commissionAsset()))
                    .toList();
        }

        BinanceDtos.OrderResponse hydrated = new BinanceDtos.OrderResponse(
                queried.symbol(), queried.orderId(), queried.clientOrderId(), queried.transactTime(),
                queried.status(), queried.side(), queried.type(), queried.origQty(),
                queried.executedQty(), queried.cummulativeQuoteQty(), fills, queried.rawJson()
        );
        int level = intent.getActionType().startsWith("BUY_L")
                ? Integer.parseInt(intent.getActionType().substring(5))
                : 0;
        recordExchangeOrderAndFills(trade, intent, hydrated, level);

        if ("SELL".equalsIgnoreCase(intent.getSide()) && exitReasonIfSell != null) {
            maybeCompleteTradeAfterSell(trade, exitReasonIfSell);
        }
        return orderIntentRepository.save(intent);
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

    private void maybeCompleteTradeAfterSell(TradeEntity trade, String exitReason) {
        BigDecimal remaining = trade.getTotalBaseAcquired().subtract(trade.getTotalBaseSold());
        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            // Partial sell — keep in EXIT_PENDING until remaining position is exited
            trade.setStatus("EXIT_PENDING");
            trade.setLastEventSummary("Partial sell filled; remaining qty=" + remaining.toPlainString());
            tradeRepository.save(trade);
            return;
        }

        Instant now = Instant.now();
        trade.setStatus("COMPLETED");
        trade.setExitReason(exitReason);
        trade.setReconciliationStatus("RECONCILED");
        trade.setCompletedAt(now);
        trade.setLastEventSummary("Completed via " + exitReason + "; Net P&L="
                + (trade.getNetPnlUsdt() != null ? trade.getNetPnlUsdt().toPlainString() : "0") + " USDT");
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

    private void handleDispatchFailure(TradeEntity trade, OrderIntentEntity intent, BinanceApiException ex) {
        if (ex.getCategory() == BinanceApiException.ErrorCategory.TIMEOUT_UNCERTAIN
                || ex.getCategory() == BinanceApiException.ErrorCategory.TRANSIENT_SERVER) {
            intent.setState("UNKNOWN_OUTCOME");
            intent.setFailureCode(ex.getCategory().name());
            intent.setFailureReason("Timeout/network uncertainty; must query clientOrderId "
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
}
