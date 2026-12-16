package com.tradebotai.execution;

import com.tradebotai.config.TradeBotProperties;
import com.tradebotai.domain.enums.OperationalState;
import com.tradebotai.domain.enums.SlotStatus;
import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.monitoring.AuditEventService;
import com.tradebotai.persistence.entity.ApiConnectionEntity;
import com.tradebotai.persistence.entity.BotRuntimeStateEntity;
import com.tradebotai.persistence.entity.MarketSnapshotEntity;
import com.tradebotai.persistence.entity.MarketSnapshotId;
import com.tradebotai.persistence.entity.OrderIntentEntity;
import com.tradebotai.persistence.entity.StrategyConfigEntity;
import com.tradebotai.persistence.entity.TradeEntity;
import com.tradebotai.persistence.entity.TradingSlotEntity;
import com.tradebotai.persistence.repo.ApiConnectionRepository;
import com.tradebotai.persistence.repo.BotRuntimeStateRepository;
import com.tradebotai.persistence.repo.MarketSnapshotRepository;
import com.tradebotai.persistence.repo.OrderIntentRepository;
import com.tradebotai.persistence.repo.StrategyConfigRepository;
import com.tradebotai.persistence.repo.TradeRepository;
import com.tradebotai.persistence.repo.TradingSlotRepository;
import com.tradebotai.scanner.MarketScannerService;
import com.tradebotai.slot.SlotCapitalManager;
import com.tradebotai.strategy.FourLevelStrategyEngine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Automated Trading Orchestrator:
 * 1. Keeps Market Scanner updated even when Bot is OFF.
 * 2. Evaluates existing active trades under the deterministic FourLevelStrategyEngine even when Bot is OFF.
 * 3. When Bot is ON and slots are EMPTY, selects highest-priority eligible Top 3 candidate,
 *    reserves full 40X + 3x fee capital, and submits Level 1 Market Buy.
 */
@Service
public class TradingOrchestratorService {

    private static final Logger log = LoggerFactory.getLogger(TradingOrchestratorService.class);
    private static final Set<String> UNRESOLVED_INTENT_STATES = Set.of(
            "CREATED", "DISPATCHING", "UNKNOWN_OUTCOME", "SUBMITTED", "PARTIALLY_FILLED"
    );

    private final BotRuntimeStateRepository runtimeStateRepository;
    private final ApiConnectionRepository apiConnectionRepository;
    private final MarketScannerService marketScannerService;
    private final MarketSnapshotRepository marketSnapshotRepository;
    private final TradingSlotRepository slotRepository;
    private final TradeRepository tradeRepository;
    private final OrderIntentRepository orderIntentRepository;
    private final StrategyConfigRepository strategyConfigRepository;
    private final SlotCapitalManager slotCapitalManager;
    private final FourLevelStrategyEngine strategyEngine;
    private final ExecutionEngineService executionEngineService;
    private final AuditEventService auditEventService;
    private final TradeBotProperties properties;
    private final boolean schedulerEnabled;

    public TradingOrchestratorService(
            BotRuntimeStateRepository runtimeStateRepository,
            ApiConnectionRepository apiConnectionRepository,
            MarketScannerService marketScannerService,
            MarketSnapshotRepository marketSnapshotRepository,
            TradingSlotRepository slotRepository,
            TradeRepository tradeRepository,
            OrderIntentRepository orderIntentRepository,
            StrategyConfigRepository strategyConfigRepository,
            SlotCapitalManager slotCapitalManager,
            FourLevelStrategyEngine strategyEngine,
            ExecutionEngineService executionEngineService,
            AuditEventService auditEventService,
            TradeBotProperties properties,
            @Value("${tradebot.scheduler.enabled:true}") boolean schedulerEnabled
    ) {
        this.runtimeStateRepository = runtimeStateRepository;
        this.apiConnectionRepository = apiConnectionRepository;
        this.marketScannerService = marketScannerService;
        this.marketSnapshotRepository = marketSnapshotRepository;
        this.slotRepository = slotRepository;
        this.tradeRepository = tradeRepository;
        this.orderIntentRepository = orderIntentRepository;
        this.strategyConfigRepository = strategyConfigRepository;
        this.slotCapitalManager = slotCapitalManager;
        this.strategyEngine = strategyEngine;
        this.executionEngineService = executionEngineService;
        this.auditEventService = auditEventService;
        this.properties = properties;
        this.schedulerEnabled = schedulerEnabled;
    }

    @Scheduled(fixedDelayString = "${tradebot.scheduler.cycle-ms:5000}")
    public void scheduledTick() {
        if (!schedulerEnabled) {
            return;
        }
        try {
            runCycle(null);
        } catch (Exception ex) {
            log.warn("Trading orchestrator cycle error: {}", ex.getMessage());
        }
    }

    /**
     * Executes one full deterministic scan -> active-trade evaluation -> new-entry cycle.
     */
    public void runCycle(String overrideBaseUrl) {
        BotRuntimeStateEntity runtime = runtimeStateRepository.findById((short) 1).orElse(null);
        if (runtime == null) {
            return;
        }
        TradingEnvironment env = runtime.getActiveEnvironment();

        // 1. Always refresh market scanner (continues while Bot is OFF)
        try {
            marketScannerService.runScan(env, overrideBaseUrl);
        } catch (Exception ex) {
            log.warn("Market scan failed in {}: {}", env, ex.getMessage());
        }

        Optional<ApiConnectionEntity> connOpt = apiConnectionRepository.findByEnvironment(env);
        if (connOpt.isEmpty() || !"CONNECTED".equals(connOpt.get().getStatus()) || !connOpt.get().isCanTrade()) {
            return;
        }

        // 2. Evaluate all existing active trades (continues even when Bot is OFF)
        List<TradeEntity> activeTrades = tradeRepository.findByCompletedAtIsNullAndStatusNot("ABORTED_BEFORE_FILL")
                .stream()
                .filter(t -> env.name().equals(t.getEnvironment()))
                .toList();

        for (TradeEntity trade : activeTrades) {
            evaluateSingleActiveTrade(trade, env, overrideBaseUrl);
        }

        // 3. New entries ONLY when Bot is ON and operational state is RUNNING
        if (!runtime.isBotEnabled() || runtime.getGlobalOperationalState() != OperationalState.RUNNING) {
            return;
        }

        tryEnterNewTradesFromTop3(env, overrideBaseUrl);
    }

    private void evaluateSingleActiveTrade(TradeEntity trade, TradingEnvironment env, String overrideBaseUrl) {
        // Exit controller owns MANUAL_EXIT_REQUESTED / EXIT_PENDING / RECOVERY trades
        if ("MANUAL_EXIT_REQUESTED".equals(trade.getStatus())
                || "EXIT_PENDING".equals(trade.getStatus())
                || "RECOVERY".equals(trade.getStatus())) {
            return;
        }

        // Never submit a new order if any order intent for this trade is still unresolved
        boolean hasUnresolved = orderIntentRepository.findByTradeIdOrderByCreatedAtAsc(trade.getId()).stream()
                .anyMatch(i -> UNRESOLVED_INTENT_STATES.contains(i.getState()));
        if (hasUnresolved) {
            return;
        }

        // Level 1 still waiting for initial buy? (e.g., ENTERING with 0 fills)
        if (trade.getCurrentLevelReached() == 0) {
            return;
        }

        Optional<MarketSnapshotEntity> snapshotOpt = marketSnapshotRepository.findById(
                new MarketSnapshotId(env.name(), trade.getSymbol())
        );
        BigDecimal currentPrice = snapshotOpt.map(MarketSnapshotEntity::getLastPrice).orElse(null);
        long staleMs = properties.binance() != null ? properties.binance().staleMarketThresholdMs() : 15000L;
        if (currentPrice == null || snapshotOpt.isEmpty()
                || Duration.between(snapshotOpt.get().getReceivedAt(), Instant.now()).toMillis() > staleMs) {
            log.warn("Market snapshot missing/stale for active trade {}; skipping strategy evaluation until fresh scan.",
                    trade.getSymbol());
            return;
        }

        BigDecimal lastCompletedPrice = switch (trade.getCurrentLevelReached()) {
            case 1 -> trade.getLevel1FillPrice();
            case 2 -> trade.getLevel2FillPrice();
            case 3 -> trade.getLevel3FillPrice();
            case 4 -> trade.getLevel4FillPrice();
            default -> null;
        };
        if (lastCompletedPrice == null || trade.getTotalBaseAcquired().compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        FourLevelStrategyEngine.TradeSnapshot tradeSnapshot = new FourLevelStrategyEngine.TradeSnapshot(
                trade.getCurrentLevelReached(),
                lastCompletedPrice,
                trade.getTotalBuyQuoteCost(),
                trade.getTotalBaseAcquired()
        );

        FourLevelStrategyEngine.StrategyDecision decision =
                strategyEngine.evaluateActiveTrade(tradeSnapshot, currentPrice);

        switch (decision.action()) {
            case TRIGGER_BUY_LEVEL -> {
                int targetLevel = decision.targetLevel();
                StrategyConfigEntity config = strategyConfigRepository.findById(trade.getStrategyConfigId())
                        .orElseThrow(() -> new IllegalStateException("Missing strategy config: " + trade.getStrategyConfigId()));
                BigDecimal amountUsdt = strategyEngine.buyAmountForLevel(config.getLevel1AmountUsdt(), targetLevel);
                slotRepository.findById(trade.getSlotNumber()).ifPresent(slot -> {
                    slot.setStatus(SlotStatus.BUY_PENDING);
                    slot.setUpdatedAt(Instant.now());
                    slotRepository.save(slot);
                });
                String idempotencyKey = "BUY_L" + targetLevel + ":" + trade.getId();
                executionEngineService.submitMarketBuy(trade, targetLevel, amountUsdt, idempotencyKey, overrideBaseUrl);
            }
            case TRIGGER_PROFIT_EXIT -> triggerAutomatedSell(
                    trade, "SELL_PROFIT", "PROFIT_TARGET", decision.reason(), overrideBaseUrl
            );
            case TRIGGER_EMERGENCY_EXIT -> triggerAutomatedSell(
                    trade, "SELL_EMERGENCY", "EMERGENCY_EXIT", decision.reason(), overrideBaseUrl
            );
            case HOLD -> {
                // No action required
            }
        }
    }

    private void triggerAutomatedSell(
            TradeEntity trade,
            String actionType,
            String exitReason,
            String reasonSummary,
            String overrideBaseUrl
    ) {
        BigDecimal remainingBase = trade.getTotalBaseAcquired().subtract(trade.getTotalBaseSold());
        if (remainingBase.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        trade.setStatus("EXIT_PENDING");
        trade.setLastEventSummary(reasonSummary);
        tradeRepository.save(trade);

        slotRepository.findById(trade.getSlotNumber()).ifPresent(slot -> {
            slot.setStatus(SlotStatus.EXIT_PENDING);
            slot.setUpdatedAt(Instant.now());
            slotRepository.save(slot);
        });

        String idempotencyKey = actionType + ":" + trade.getId();
        executionEngineService.submitMarketSell(
                trade, actionType, exitReason, remainingBase, idempotencyKey, overrideBaseUrl
        );
    }

    private void tryEnterNewTradesFromTop3(TradingEnvironment env, String overrideBaseUrl) {
        List<TradingSlotEntity> emptySlots = slotRepository.findAllByOrderBySlotNumberAsc().stream()
                .filter(s -> s.getStatus() == SlotStatus.EMPTY && s.getCurrentTradeId() == null)
                .toList();
        if (emptySlots.isEmpty()) {
            return;
        }

        MarketScannerService.MarketViewResponse marketView = marketScannerService.getMarketView(env);
        List<MarketScannerService.MarketSnapshotDto> top3 = marketView.top3();
        if (top3 == null || top3.isEmpty()) {
            return;
        }

        StrategyConfigEntity activeStrategy = strategyConfigRepository.findFirstByIsActiveTrue().orElse(null);
        if (activeStrategy == null) {
            return;
        }

        for (MarketScannerService.MarketSnapshotDto candidate : top3) {
            if (slotRepository.findAllByOrderBySlotNumberAsc().stream()
                    .noneMatch(s -> s.getStatus() == SlotStatus.EMPTY && s.getCurrentTradeId() == null)) {
                break;
            }
            try {
                TradeEntity trade = slotCapitalManager.allocateSlotAndReserveCapital(env, candidate.symbol());
                executionEngineService.submitMarketBuy(
                        trade,
                        1,
                        activeStrategy.getLevel1AmountUsdt(),
                        "BUY_L1:" + trade.getId(),
                        overrideBaseUrl
                );
            } catch (IllegalStateException blocked) {
                log.debug("Candidate {} skipped/blocked: {}", candidate.symbol(), blocked.getMessage());
                auditEventService.record(
                        "ENTRY_SKIPPED_OR_BLOCKED",
                        env.name(),
                        null,
                        null,
                        null,
                        UUID.randomUUID(),
                        "ORCHESTRATOR",
                        null,
                        null,
                        "Skipped " + candidate.symbol() + ": " + blocked.getMessage(),
                        "{}"
                );
            }
        }
    }
}
