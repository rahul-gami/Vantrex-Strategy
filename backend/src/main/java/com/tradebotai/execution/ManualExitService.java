package com.tradebotai.execution;

import com.tradebotai.domain.enums.SlotStatus;
import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.exchange.ApiConnectionService;
import com.tradebotai.exchange.BinanceApiException;
import com.tradebotai.exchange.BinanceRestClient;
import com.tradebotai.monitoring.AuditEventService;
import com.tradebotai.persistence.entity.ApiConnectionEntity;
import com.tradebotai.persistence.entity.OrderIntentEntity;
import com.tradebotai.persistence.entity.OutboxActionEntity;
import com.tradebotai.persistence.entity.TradeEntity;
import com.tradebotai.persistence.entity.TradingSlotEntity;
import com.tradebotai.persistence.repo.ApiConnectionRepository;
import com.tradebotai.persistence.repo.CapitalReservationRepository;
import com.tradebotai.persistence.repo.OrderIntentRepository;
import com.tradebotai.persistence.repo.OutboxActionRepository;
import com.tradebotai.persistence.repo.TradeRepository;
import com.tradebotai.persistence.repo.TradingSlotRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Sections 9 & 18.4: Controlled, idempotent per-trade Manual Exit workflow.
 * Uses split transactions so PESSIMISTIC_WRITE locks are released before Binance HTTP calls
 * and never deadlock with ExecutionEngineService's REQUIRES_NEW transactions.
 */
@Service
public class ManualExitService {

    private static final Set<String> OPEN_OR_UNCERTAIN_STATES = Set.of(
            "CREATED", "DISPATCHING", "UNKNOWN_OUTCOME", "SUBMITTED", "PARTIALLY_FILLED"
    );

    private final TradingSlotRepository slotRepository;
    private final TradeRepository tradeRepository;
    private final OrderIntentRepository orderIntentRepository;
    private final CapitalReservationRepository reservationRepository;
    private final ApiConnectionRepository connectionRepository;
    private final ApiConnectionService apiConnectionService;
    private final BinanceRestClient restClient;
    private final ExecutionEngineService executionEngineService;
    private final OutboxActionRepository outboxActionRepository;
    private final AuditEventService auditEventService;
    private final TransactionTemplate requiresNewTx;

    public ManualExitService(
            TradingSlotRepository slotRepository,
            TradeRepository tradeRepository,
            OrderIntentRepository orderIntentRepository,
            CapitalReservationRepository reservationRepository,
            ApiConnectionRepository connectionRepository,
            ApiConnectionService apiConnectionService,
            BinanceRestClient restClient,
            ExecutionEngineService executionEngineService,
            OutboxActionRepository outboxActionRepository,
            AuditEventService auditEventService
    ) {
        this(slotRepository, tradeRepository, orderIntentRepository, reservationRepository,
                connectionRepository, apiConnectionService, restClient, executionEngineService,
                outboxActionRepository, auditEventService, null);
    }

    @Autowired
    public ManualExitService(
            TradingSlotRepository slotRepository,
            TradeRepository tradeRepository,
            OrderIntentRepository orderIntentRepository,
            CapitalReservationRepository reservationRepository,
            ApiConnectionRepository connectionRepository,
            ApiConnectionService apiConnectionService,
            BinanceRestClient restClient,
            ExecutionEngineService executionEngineService,
            OutboxActionRepository outboxActionRepository,
            AuditEventService auditEventService,
            PlatformTransactionManager transactionManager
    ) {
        this.slotRepository = slotRepository;
        this.tradeRepository = tradeRepository;
        this.orderIntentRepository = orderIntentRepository;
        this.reservationRepository = reservationRepository;
        this.connectionRepository = connectionRepository;
        this.apiConnectionService = apiConnectionService;
        this.restClient = restClient;
        this.executionEngineService = executionEngineService;
        this.outboxActionRepository = outboxActionRepository;
        this.auditEventService = auditEventService;
        if (transactionManager != null) {
            this.requiresNewTx = new TransactionTemplate(transactionManager);
            this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        } else {
            this.requiresNewTx = null;
        }
    }

    public ManualExitResult requestManualExit(short slotNumber, String actor, String overrideBaseUrl) {
        // Phase A (Atomic DB Transaction): Lock slot & trade, mark MANUAL_EXIT_REQUESTED, release locks
        ExitLockState lockState = inTx(() -> {
            TradingSlotEntity slot = slotRepository.findByIdForUpdate(slotNumber)
                    .orElseThrow(() -> new IllegalArgumentException("Invalid slot number: " + slotNumber));

            if (slot.getStatus() == SlotStatus.EMPTY || slot.getCurrentTradeId() == null) {
                throw new IllegalStateException("Slot " + slotNumber + " is EMPTY; no active trade to exit.");
            }

            TradeEntity trade = tradeRepository.findByIdForUpdate(slot.getCurrentTradeId())
                    .orElseThrow(() -> new IllegalStateException("Active trade not found for Slot " + slotNumber));

            if ("COMPLETED".equals(trade.getStatus()) || "ABORTED_BEFORE_FILL".equals(trade.getStatus())) {
                return new ExitLockState(trade, slot, true);
            }

            if (!"MANUAL_EXIT_REQUESTED".equals(trade.getStatus()) && !"EXIT_PENDING".equals(trade.getStatus())) {
                String prevStatus = trade.getStatus();
                trade.setStatus("MANUAL_EXIT_REQUESTED");
                trade.setLastEventSummary("Manual Exit requested by " + (actor != null ? actor : "USER"));
                tradeRepository.save(trade);

                slot.setStatus(SlotStatus.EXIT_PENDING);
                slot.setUpdatedAt(Instant.now());
                slotRepository.save(slot);

                auditEventService.record(
                        "MANUAL_EXIT_REQUESTED",
                        trade.getEnvironment(),
                        trade.getId(),
                        slotNumber,
                        null,
                        UUID.randomUUID(),
                        actor != null ? actor : "USER",
                        prevStatus,
                        "MANUAL_EXIT_REQUESTED",
                        "Manual Exit requested for " + trade.getSymbol() + " in Slot " + slotNumber,
                        "{}"
                );
            }
            return new ExitLockState(trade, slot, false);
        });

        if (lockState.alreadyFinalized()) {
            return new ManualExitResult(slotNumber, lockState.trade().getId(), lockState.trade().getSymbol(),
                    lockState.trade().getStatus(), "Trade already finalized.");
        }

        return executeExitWorkflow(lockState.trade(), lockState.slot(), overrideBaseUrl);
    }

    public ManualExitResult executeExitWorkflow(TradeEntity tradeInput, TradingSlotEntity slotInput, String overrideBaseUrl) {
        TradingEnvironment env = TradingEnvironment.valueOf(tradeInput.getEnvironment());
        ConnSnapshot connSnap = inTx(() -> {
            ApiConnectionEntity conn = connectionRepository.findByEnvironment(env).orElse(null);
            if (conn == null || !"CONNECTED".equals(conn.getStatus())) {
                return null;
            }
            List<OrderIntentEntity> openBuys = orderIntentRepository.findByTradeIdOrderByCreatedAtAsc(tradeInput.getId())
                    .stream()
                    .filter(i -> "BUY".equalsIgnoreCase(i.getSide()) && OPEN_OR_UNCERTAIN_STATES.contains(i.getState()))
                    .toList();
            return new ConnSnapshot(conn.getAuthMethod(), apiConnectionService.decryptCredentials(conn), openBuys);
        });

        if (connSnap == null) {
            return inTx(() -> deferExitToOutbox(tradeInput, slotInput,
                    "Binance connection unavailable; exit preserved in EXIT_PENDING."));
        }

        // 1. Cancel open/pending BUY orders and reconcile cancel/fill race outside DB lock
        for (OrderIntentEntity intent : connSnap.openBuyIntents()) {
            try {
                if ("SUBMITTED".equals(intent.getState()) || "PARTIALLY_FILLED".equals(intent.getState())) {
                    try {
                        restClient.cancelOrderByClientOrderId(
                                env, overrideBaseUrl, connSnap.authMethod(),
                                connSnap.creds().apiKey(), connSnap.creds().secretMaterial(),
                                tradeInput.getSymbol(), intent.getClientOrderId()
                        );
                    } catch (BinanceApiException ignored) {
                        // Cancel/fill race -> reconcile below via queryOrderByClientOrderId
                    }
                }
                executionEngineService.reconcileUnknownIntent(intent, null, overrideBaseUrl);
            } catch (BinanceApiException ex) {
                return inTx(() -> deferExitToOutbox(tradeInput, slotInput,
                        "Waiting to reconcile open buy order " + intent.getClientOrderId() + ": " + ex.getMessage()));
            }
        }

        // 2. Verify NO unresolved BUY order remains before submitting SELL
        PreSellCheck check = inTx(() -> {
            TradeEntity freshTrade = tradeRepository.findById(tradeInput.getId()).orElseThrow();
            TradingSlotEntity freshSlot = slotRepository.findById(slotInput.getSlotNumber()).orElseThrow();
            List<OrderIntentEntity> postCancelIntents = orderIntentRepository.findByTradeIdOrderByCreatedAtAsc(freshTrade.getId());
            boolean stillOpenBuy = postCancelIntents.stream()
                    .anyMatch(i -> "BUY".equalsIgnoreCase(i.getSide()) && OPEN_OR_UNCERTAIN_STATES.contains(i.getState()));
            if (stillOpenBuy) {
                return new PreSellCheck(freshTrade, freshSlot, true, BigDecimal.ZERO, null, null);
            }
            BigDecimal remainingBase = freshTrade.getTotalBaseAcquired().subtract(freshTrade.getTotalBaseSold());
            if (remainingBase.compareTo(BigDecimal.ZERO) <= 0) {
                Instant now = Instant.now();
                if (freshTrade.getTotalBaseAcquired().compareTo(BigDecimal.ZERO) == 0) {
                    freshTrade.setStatus("ABORTED_BEFORE_FILL");
                    freshTrade.setLastEventSummary("Manual Exit completed: open buy cancelled before any fill.");
                } else {
                    freshTrade.setStatus("COMPLETED");
                    freshTrade.setExitReason("MANUAL_EXIT");
                    freshTrade.setLastEventSummary("Manual Exit completed; no remaining bot-owned position.");
                }
                if (!"DISCREPANCY".equals(freshTrade.getReconciliationStatus())) {
                    freshTrade.setReconciliationStatus("RECONCILED");
                }
                freshTrade.setCompletedAt(now);
                tradeRepository.save(freshTrade);

                reservationRepository.findByTradeId(freshTrade.getId()).ifPresent(res -> {
                    BigDecimal released = res.getTotalReservedUsdt()
                            .subtract(res.getDeployedPrincipalUsdt())
                            .subtract(res.getActualFeesUsdt())
                            .max(BigDecimal.ZERO);
                    res.setReleasedUsdt(released);
                    res.setStatus("RELEASED");
                    res.setReleasedAt(now);
                    reservationRepository.save(res);
                });

                freshSlot.setStatus(SlotStatus.EMPTY);
                freshSlot.setCurrentTradeId(null);
                freshSlot.setBlockedReason(null);
                freshSlot.setUpdatedAt(now);
                slotRepository.save(freshSlot);

                return new PreSellCheck(freshTrade, freshSlot, false, BigDecimal.ZERO, null,
                        new ManualExitResult(freshSlot.getSlotNumber(), freshTrade.getId(), freshTrade.getSymbol(),
                                freshTrade.getStatus(), freshTrade.getLastEventSummary()));
            }

            String idempotencyKey = "SELL_MANUAL:" + freshTrade.getId();
            OrderIntentEntity existingSell = orderIntentRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
            return new PreSellCheck(freshTrade, freshSlot, false, remainingBase, existingSell, null);
        });

        if (check.stillOpenBuy()) {
            return inTx(() -> deferExitToOutbox(check.trade(), check.slot(),
                    "Buy order still unresolved after cancel attempt; waiting to reconcile before SELL."));
        }
        if (check.finalizedResult() != null) {
            return check.finalizedResult();
        }

        // 3. Execute or reconcile idempotent Market Sell outside outer transaction
        OrderIntentEntity sellIntent = check.existingSell();
        if (sellIntent != null && ("UNKNOWN_OUTCOME".equals(sellIntent.getState())
                || "DISPATCHING".equals(sellIntent.getState())
                || "SUBMITTED".equals(sellIntent.getState())
                || "PARTIALLY_FILLED".equals(sellIntent.getState()))) {
            try {
                sellIntent = executionEngineService.reconcileUnknownIntent(sellIntent, "MANUAL_EXIT", overrideBaseUrl);
            } catch (BinanceApiException ex) {
                return inTx(() -> deferExitToOutbox(check.trade(), check.slot(),
                        "Reconciling pending manual sell: " + ex.getMessage()));
            }
        } else if (sellIntent == null) {
            sellIntent = executionEngineService.submitMarketSell(
                    check.trade(), "SELL_MANUAL", "MANUAL_EXIT", check.remainingBase(),
                    "SELL_MANUAL:" + check.trade().getId(), overrideBaseUrl
            );
        }

        final OrderIntentEntity finalSellIntent = sellIntent;
        return inTx(() -> {
            TradeEntity reloaded = tradeRepository.findById(check.trade().getId()).orElse(check.trade());
            if (!"COMPLETED".equals(reloaded.getStatus()) && !"ABORTED_BEFORE_FILL".equals(reloaded.getStatus())) {
                return deferExitToOutbox(reloaded, check.slot(),
                        "Manual sell state=" + finalSellIntent.getState() + "; preserved in EXIT_PENDING until confirmed.");
            }
            return new ManualExitResult(check.slot().getSlotNumber(), reloaded.getId(), reloaded.getSymbol(),
                    reloaded.getStatus(), reloaded.getLastEventSummary());
        });
    }

    private ManualExitResult deferExitToOutbox(TradeEntity tradeInput, TradingSlotEntity slotInput, String message) {
        TradeEntity trade = tradeRepository.findById(tradeInput.getId()).orElse(tradeInput);
        TradingSlotEntity slot = slotRepository.findById(slotInput.getSlotNumber()).orElse(slotInput);

        trade.setStatus("EXIT_PENDING");
        trade.setLastEventSummary(message);
        tradeRepository.save(trade);

        slot.setStatus(SlotStatus.EXIT_PENDING);
        slot.setUpdatedAt(Instant.now());
        slotRepository.save(slot);

        OutboxActionEntity outbox = outboxActionRepository
                .findFirstByAggregateIdAndActionTypeAndStatusIn(
                        trade.getId(),
                        "COMPLETE_MANUAL_EXIT",
                        List.of("PENDING", "IN_PROGRESS", "RETRY_WAIT")
                )
                .orElseGet(() -> {
                    OutboxActionEntity e = new OutboxActionEntity();
                    e.setId(UUID.randomUUID());
                    e.setAggregateType("TRADE");
                    e.setAggregateId(trade.getId());
                    e.setSlotNumber(slot.getSlotNumber());
                    e.setActionType("COMPLETE_MANUAL_EXIT");
                    e.setPayloadJson("{}");
                    e.setStatus("PENDING");
                    e.setRetryCount(0);
                    e.setCreatedAt(Instant.now());
                    return e;
                });
        outbox.setNextRetryAt(Instant.now().plusSeconds(5));
        outbox.setLastError(message);
        outbox.setUpdatedAt(Instant.now());
        outboxActionRepository.save(outbox);

        return new ManualExitResult(slot.getSlotNumber(), trade.getId(), trade.getSymbol(), "EXIT_PENDING", message);
    }

    private <T> T inTx(Supplier<T> work) {
        if (requiresNewTx != null) {
            return requiresNewTx.execute(status -> work.get());
        }
        return work.get();
    }

    private record ExitLockState(TradeEntity trade, TradingSlotEntity slot, boolean alreadyFinalized) {}

    private record ConnSnapshot(
            com.tradebotai.domain.enums.AuthMethod authMethod,
            ApiConnectionService.DecryptedCredentials creds,
            List<OrderIntentEntity> openBuyIntents
    ) {}

    private record PreSellCheck(
            TradeEntity trade,
            TradingSlotEntity slot,
            boolean stillOpenBuy,
            BigDecimal remainingBase,
            OrderIntentEntity existingSell,
            ManualExitResult finalizedResult
    ) {}

    public record ManualExitResult(
            short slotNumber,
            UUID tradeId,
            String symbol,
            String status,
            String message
    ) {}
}
