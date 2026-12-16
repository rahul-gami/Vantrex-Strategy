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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Sections 9 & 18.4: Controlled, idempotent per-trade Manual Exit workflow.
 * - Atomically blocks new strategy averaging buys.
 * - Cancels open buy orders belonging to that trade and reconciles cancel/fill races.
 * - Sells only remaining bot-owned base quantity.
 * - Preserves EXIT_PENDING and queues outbox recovery if Binance/network is unavailable.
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
    }

    @Transactional
    public ManualExitResult requestManualExit(short slotNumber, String actor, String overrideBaseUrl) {
        TradingSlotEntity slot = slotRepository.findByIdForUpdate(slotNumber)
                .orElseThrow(() -> new IllegalArgumentException("Invalid slot number: " + slotNumber));

        if (slot.getStatus() == SlotStatus.EMPTY || slot.getCurrentTradeId() == null) {
            throw new IllegalStateException("Slot " + slotNumber + " is EMPTY; no active trade to exit.");
        }

        TradeEntity trade = tradeRepository.findByIdForUpdate(slot.getCurrentTradeId())
                .orElseThrow(() -> new IllegalStateException("Active trade not found for Slot " + slotNumber));

        if ("COMPLETED".equals(trade.getStatus()) || "ABORTED_BEFORE_FILL".equals(trade.getStatus())) {
            return new ManualExitResult(slotNumber, trade.getId(), trade.getSymbol(), trade.getStatus(),
                    "Trade already finalized.");
        }

        // Idempotent: atomically transfer ownership to exit controller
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

        return executeExitWorkflow(trade, slot, overrideBaseUrl);
    }

    @Transactional
    public ManualExitResult executeExitWorkflow(TradeEntity trade, TradingSlotEntity slot, String overrideBaseUrl) {
        TradingEnvironment env = TradingEnvironment.valueOf(trade.getEnvironment());
        ApiConnectionEntity conn = connectionRepository.findByEnvironment(env).orElse(null);
        if (conn == null || !"CONNECTED".equals(conn.getStatus())) {
            return deferExitToOutbox(trade, slot, "Binance connection unavailable; exit preserved in EXIT_PENDING.");
        }

        ApiConnectionService.DecryptedCredentials creds = apiConnectionService.decryptCredentials(conn);

        // 1. Cancel any open/pending BUY orders for this trade and reconcile cancel/fill race
        List<OrderIntentEntity> intents = orderIntentRepository.findByTradeIdOrderByCreatedAtAsc(trade.getId());
        for (OrderIntentEntity intent : intents) {
            if ("BUY".equalsIgnoreCase(intent.getSide()) && OPEN_OR_UNCERTAIN_STATES.contains(intent.getState())) {
                try {
                    if ("SUBMITTED".equals(intent.getState()) || "PARTIALLY_FILLED".equals(intent.getState())) {
                        try {
                            restClient.cancelOrderByClientOrderId(
                                    env, overrideBaseUrl, conn.getAuthMethod(), creds.apiKey(), creds.secretMaterial(),
                                    trade.getSymbol(), intent.getClientOrderId()
                            );
                        } catch (BinanceApiException cancelEx) {
                            // Order may have filled just before cancel arrived (cancel/fill race) -> reconcile below
                        }
                    }
                    executionEngineService.reconcileUnknownIntent(intent, null, overrideBaseUrl);
                } catch (BinanceApiException ex) {
                    return deferExitToOutbox(trade, slot,
                            "Waiting to reconcile open buy order " + intent.getClientOrderId() + ": " + ex.getMessage());
                }
            }
        }

        // Reload trade after reconciliation of any partial/race fills
        trade = tradeRepository.findById(trade.getId()).orElseThrow();
        BigDecimal remainingBase = trade.getTotalBaseAcquired().subtract(trade.getTotalBaseSold());

        if (remainingBase.compareTo(BigDecimal.ZERO) <= 0) {
            Instant now = Instant.now();
            if (trade.getTotalBaseAcquired().compareTo(BigDecimal.ZERO) == 0) {
                trade.setStatus("ABORTED_BEFORE_FILL");
                trade.setLastEventSummary("Manual Exit completed: open buy cancelled before any fill.");
            } else {
                trade.setStatus("COMPLETED");
                trade.setExitReason("MANUAL_EXIT");
                trade.setLastEventSummary("Manual Exit completed; no remaining bot-owned position.");
            }
            trade.setReconciliationStatus("RECONCILED");
            trade.setCompletedAt(now);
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

            slot.setStatus(SlotStatus.EMPTY);
            slot.setCurrentTradeId(null);
            slot.setBlockedReason(null);
            slot.setUpdatedAt(now);
            slotRepository.save(slot);

            return new ManualExitResult(slot.getSlotNumber(), trade.getId(), trade.getSymbol(),
                    trade.getStatus(), trade.getLastEventSummary());
        }

        // 2. Submit idempotent Market Sell for remaining bot-owned quantity only
        String idempotencyKey = "SELL_MANUAL:" + trade.getId();
        OrderIntentEntity sellIntent = orderIntentRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (sellIntent != null && "UNKNOWN_OUTCOME".equals(sellIntent.getState())) {
            try {
                sellIntent = executionEngineService.reconcileUnknownIntent(sellIntent, "MANUAL_EXIT", overrideBaseUrl);
            } catch (BinanceApiException ex) {
                return deferExitToOutbox(trade, slot, "Reconciling pending manual sell: " + ex.getMessage());
            }
        } else if (sellIntent == null) {
            sellIntent = executionEngineService.submitMarketSell(
                    trade, "SELL_MANUAL", "MANUAL_EXIT", remainingBase, idempotencyKey, overrideBaseUrl
            );
        }

        trade = tradeRepository.findById(trade.getId()).orElseThrow();
        if (!"COMPLETED".equals(trade.getStatus())) {
            return deferExitToOutbox(trade, slot,
                    "Manual sell state=" + sellIntent.getState() + "; preserved in EXIT_PENDING until confirmed.");
        }

        return new ManualExitResult(slot.getSlotNumber(), trade.getId(), trade.getSymbol(),
                trade.getStatus(), trade.getLastEventSummary());
    }

    private ManualExitResult deferExitToOutbox(TradeEntity trade, TradingSlotEntity slot, String message) {
        trade.setStatus("EXIT_PENDING");
        trade.setLastEventSummary(message);
        tradeRepository.save(trade);

        slot.setStatus(SlotStatus.EXIT_PENDING);
        slot.setUpdatedAt(Instant.now());
        slotRepository.save(slot);

        OutboxActionEntity outbox = new OutboxActionEntity();
        outbox.setId(UUID.randomUUID());
        outbox.setAggregateType("TRADE");
        outbox.setAggregateId(trade.getId());
        outbox.setSlotNumber(slot.getSlotNumber());
        outbox.setActionType("MANUAL_EXIT_RETRY");
        outbox.setPayloadJson("{}");
        outbox.setStatus("PENDING");
        outbox.setRetryCount(0);
        outbox.setNextRetryAt(Instant.now().plusSeconds(5));
        outbox.setLastError(message);
        outbox.setCreatedAt(Instant.now());
        outbox.setUpdatedAt(Instant.now());
        outboxActionRepository.save(outbox);

        return new ManualExitResult(slot.getSlotNumber(), trade.getId(), trade.getSymbol(), "EXIT_PENDING", message);
    }

    public record ManualExitResult(
            short slotNumber,
            UUID tradeId,
            String symbol,
            String status,
            String message
    ) {}
}
