package com.tradebotai.execution;

import com.tradebotai.domain.enums.OperationalState;
import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.monitoring.AuditEventService;
import com.tradebotai.persistence.entity.BotRuntimeStateEntity;
import com.tradebotai.persistence.entity.OrderIntentEntity;
import com.tradebotai.persistence.entity.OutboxActionEntity;
import com.tradebotai.persistence.entity.SystemHealthEntity;
import com.tradebotai.persistence.entity.TradeEntity;
import com.tradebotai.persistence.entity.TradingSlotEntity;
import com.tradebotai.persistence.repo.BotRuntimeStateRepository;
import com.tradebotai.persistence.repo.OrderIntentRepository;
import com.tradebotai.persistence.repo.OutboxActionRepository;
import com.tradebotai.persistence.repo.SystemHealthRepository;
import com.tradebotai.persistence.repo.TradeRepository;
import com.tradebotai.persistence.repo.TradingSlotRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Sections 11.1, 11.4, 18.5: Startup & Runtime Recovery Engine + Persistent Outbox Processor.
 * - On startup, reconciles all unresolved OrderIntents with Binance via clientOrderId.
 * - Resumes pending Manual Exits without losing trade state or resetting slots to EMPTY.
 * - Retries OutboxActionEntity items with bounded exponential backoff + jitter.
 */
@Service
public class TradeRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(TradeRecoveryService.class);
    private static final Set<String> UNRESOLVED_INTENTS = Set.of(
            "DISPATCHING", "UNKNOWN_OUTCOME", "SUBMITTED", "PARTIALLY_FILLED"
    );

    private final BotRuntimeStateRepository runtimeStateRepository;
    private final OrderIntentRepository orderIntentRepository;
    private final TradeRepository tradeRepository;
    private final TradingSlotRepository slotRepository;
    private final OutboxActionRepository outboxActionRepository;
    private final ExecutionEngineService executionEngineService;
    private final ManualExitService manualExitService;
    private final SystemHealthRepository systemHealthRepository;
    private final AuditEventService auditEventService;
    private final boolean schedulerEnabled;

    public TradeRecoveryService(
            BotRuntimeStateRepository runtimeStateRepository,
            OrderIntentRepository orderIntentRepository,
            TradeRepository tradeRepository,
            TradingSlotRepository slotRepository,
            OutboxActionRepository outboxActionRepository,
            ExecutionEngineService executionEngineService,
            ManualExitService manualExitService,
            SystemHealthRepository systemHealthRepository,
            AuditEventService auditEventService,
            @Value("${tradebot.scheduler.enabled:true}") boolean schedulerEnabled
    ) {
        this.runtimeStateRepository = runtimeStateRepository;
        this.orderIntentRepository = orderIntentRepository;
        this.tradeRepository = tradeRepository;
        this.slotRepository = slotRepository;
        this.outboxActionRepository = outboxActionRepository;
        this.executionEngineService = executionEngineService;
        this.manualExitService = manualExitService;
        this.systemHealthRepository = systemHealthRepository;
        this.auditEventService = auditEventService;
        this.schedulerEnabled = schedulerEnabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        if (!schedulerEnabled) {
            return;
        }
        recoverAndProcessOutbox(null);
    }

    @Scheduled(fixedDelayString = "${tradebot.scheduler.recovery-ms:10000}")
    public void scheduledRecovery() {
        if (!schedulerEnabled) {
            return;
        }
        recoverAndProcessOutbox(null);
    }

    @Transactional
    public RecoveryReport recoverAndProcessOutbox(String overrideBaseUrl) {
        int reconciledIntents = 0;
        int resumedExits = 0;
        int processedOutbox = 0;
        int failures = 0;

        BotRuntimeStateEntity runtime = runtimeStateRepository.findById((short) 1).orElse(null);
        OperationalState originalOpState = runtime != null ? runtime.getGlobalOperationalState() : OperationalState.PAUSED;

        List<OrderIntentEntity> unresolved = orderIntentRepository.findByStateIn(UNRESOLVED_INTENTS);
        if (!unresolved.isEmpty() && runtime != null) {
            runtime.setGlobalOperationalState(OperationalState.SYNCING);
            runtime.setUpdatedAt(Instant.now());
            runtimeStateRepository.save(runtime);
        }

        for (OrderIntentEntity intent : unresolved) {
            try {
                String exitReason = switch (intent.getActionType()) {
                    case "SELL_PROFIT" -> "PROFIT_TARGET";
                    case "SELL_EMERGENCY" -> "EMERGENCY_EXIT";
                    case "SELL_MANUAL" -> "MANUAL_EXIT";
                    default -> null;
                };
                executionEngineService.reconcileUnknownIntent(intent, exitReason, overrideBaseUrl);
                reconciledIntents++;
            } catch (Exception ex) {
                failures++;
                log.warn("Recovery could not reconcile intent {}: {}", intent.getClientOrderId(), ex.getMessage());
            }
        }

        List<OutboxActionEntity> pendingActions = outboxActionRepository
                .findByStatusInAndNextRetryAtLessThanEqualOrderByCreatedAtAsc(
                        List.of("PENDING", "RETRY_WAIT"),
                        Instant.now()
                );

        for (OutboxActionEntity action : pendingActions) {
            try {
                boolean completed = true;
                if ("COMPLETE_MANUAL_EXIT".equals(action.getActionType())) {
                    TradeEntity trade = tradeRepository.findById(action.getAggregateId()).orElse(null);
                    TradingSlotEntity slot = action.getSlotNumber() != null
                            ? slotRepository.findById(action.getSlotNumber()).orElse(null)
                            : null;
                    if (trade != null && slot != null
                            && !"COMPLETED".equals(trade.getStatus())
                            && !"ABORTED_BEFORE_FILL".equals(trade.getStatus())) {
                        ManualExitService.ManualExitResult exitRes =
                                manualExitService.executeExitWorkflow(trade, slot, overrideBaseUrl);
                        resumedExits++;
                        completed = "COMPLETED".equals(exitRes.status())
                                || "ABORTED_BEFORE_FILL".equals(exitRes.status());
                    }
                }
                if (completed) {
                    action.setStatus("SUCCEEDED");
                    action.setUpdatedAt(Instant.now());
                    outboxActionRepository.save(action);
                    processedOutbox++;
                } else {
                    int nextRetry = action.getRetryCount() + 1;
                    action.setRetryCount(nextRetry);
                    long backoffSeconds = Math.min(60L, 1L << Math.min(6, nextRetry));
                    long jitter = ThreadLocalRandom.current().nextLong(0, 3);
                    action.setStatus(nextRetry >= 25 ? "DEAD_LETTER_BLOCKED" : "RETRY_WAIT");
                    action.setNextRetryAt(Instant.now().plusSeconds(backoffSeconds + jitter));
                    action.setUpdatedAt(Instant.now());
                    outboxActionRepository.save(action);
                    failures++;
                }
            } catch (Exception ex) {
                failures++;
                int nextRetry = action.getRetryCount() + 1;
                action.setRetryCount(nextRetry);
                long backoffSeconds = Math.min(60L, 1L << Math.min(6, nextRetry));
                long jitter = ThreadLocalRandom.current().nextLong(0, 3);
                action.setStatus(nextRetry >= 25 ? "DEAD_LETTER_BLOCKED" : "RETRY_WAIT");
                action.setNextRetryAt(Instant.now().plusSeconds(backoffSeconds + jitter));
                action.setLastError(ex.getMessage());
                action.setUpdatedAt(Instant.now());
                outboxActionRepository.save(action);
            }
        }

        // Resume any automated EXIT_PENDING trades (Profit/Emergency) with remaining base and no in-flight sell intent
        List<TradeEntity> pendingExits = tradeRepository.findByCompletedAtIsNullAndStatusNot("ABORTED_BEFORE_FILL")
                .stream()
                .filter(t -> "EXIT_PENDING".equals(t.getStatus()))
                .toList();
        for (TradeEntity trade : pendingExits) {
            try {
                boolean hasManualOutbox = outboxActionRepository
                        .findFirstByAggregateIdAndActionTypeAndStatusIn(
                                trade.getId(), "COMPLETE_MANUAL_EXIT", List.of("PENDING", "IN_PROGRESS", "RETRY_WAIT")
                        )
                        .isPresent();
                if (hasManualOutbox) {
                    continue;
                }
                List<OrderIntentEntity> tradeIntents = orderIntentRepository.findByTradeIdOrderByCreatedAtAsc(trade.getId());
                boolean hasInFlight = tradeIntents.stream()
                        .anyMatch(i -> UNRESOLVED_INTENTS.contains(i.getState()) || "CREATED".equals(i.getState()));
                if (hasInFlight) {
                    continue;
                }
                java.math.BigDecimal remaining = trade.getTotalBaseAcquired().subtract(trade.getTotalBaseSold());
                if (remaining.compareTo(java.math.BigDecimal.ZERO) > 0) {
                    OrderIntentEntity lastSell = tradeIntents.stream()
                            .filter(i -> "SELL".equalsIgnoreCase(i.getSide()))
                            .reduce((a, b) -> b)
                            .orElse(null);
                    String actionType = lastSell != null ? lastSell.getActionType() : "SELL_PROFIT";
                    String exitReason = "SELL_EMERGENCY".equals(actionType) ? "EMERGENCY_EXIT" : "PROFIT_TARGET";
                    long sellAttempt = tradeIntents.stream().filter(i -> "SELL".equalsIgnoreCase(i.getSide())).count() + 1;
                    String retryKey = actionType + "_RETRY_" + sellAttempt + ":" + trade.getId();
                    executionEngineService.submitMarketSell(trade, actionType, exitReason, remaining, retryKey, overrideBaseUrl);
                    resumedExits++;
                }
            } catch (Exception ex) {
                failures++;
                log.warn("Recovery could not resume automated exit for {}: {}", trade.getSymbol(), ex.getMessage());
            }
        }

        if (runtime != null && runtime.getGlobalOperationalState() == OperationalState.SYNCING) {
            runtime.setGlobalOperationalState(
                    runtime.isBotEnabled() ? OperationalState.RUNNING : originalOpState
            );
            runtime.setUpdatedAt(Instant.now());
            runtimeStateRepository.save(runtime);
        }

        if (reconciledIntents > 0 || resumedExits > 0) {
            String env = runtime != null ? runtime.getActiveEnvironment().name() : TradingEnvironment.SPOT_TESTNET.name();
            auditEventService.record(
                    "RECOVERY_CYCLE_COMPLETED",
                    env,
                    null,
                    null,
                    null,
                    UUID.randomUUID(),
                    "RECOVERY",
                    null,
                    null,
                    "Reconciled " + reconciledIntents + " order intent(s), resumed " + resumedExits + " exit(s).",
                    "{}"
            );
        }

        SystemHealthEntity recoveryHealth = systemHealthRepository.findById("RECOVERY_ENGINE")
                .orElseGet(() -> {
                    SystemHealthEntity e = new SystemHealthEntity();
                    e.setComponent("RECOVERY_ENGINE");
                    return e;
                });
        recoveryHealth.setStatus(failures == 0 ? "UP" : "DEGRADED");
        recoveryHealth.setLatencyMs(0L);
        recoveryHealth.setLastSuccessAt(failures == 0 ? Instant.now() : recoveryHealth.getLastSuccessAt());
        recoveryHealth.setErrorCode(failures == 0 ? null : "RECOVERY_PARTIAL_FAILURE");
        recoveryHealth.setErrorMessage(failures == 0 ? "Recovery & outbox healthy" : failures + " recovery item(s) pending retry");
        recoveryHealth.setObservedAt(Instant.now());
        systemHealthRepository.save(recoveryHealth);

        return new RecoveryReport(reconciledIntents, resumedExits, processedOutbox, failures);
    }

    public record RecoveryReport(int reconciledIntents, int resumedExits, int processedOutbox, int failures) {}
}
