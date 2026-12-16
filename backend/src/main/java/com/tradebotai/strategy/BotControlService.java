package com.tradebotai.strategy;

import com.tradebotai.config.TradeBotProperties;
import com.tradebotai.domain.enums.OperationalState;
import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.monitoring.AuditEventService;
import com.tradebotai.persistence.entity.ApiConnectionEntity;
import com.tradebotai.persistence.entity.BotRuntimeStateEntity;
import com.tradebotai.persistence.repo.ApiConnectionRepository;
import com.tradebotai.persistence.repo.BotRuntimeStateRepository;
import com.tradebotai.persistence.repo.OwnerDecisionGateRepository;
import com.tradebotai.slot.UpdateLockService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Section 2.3: Simple Bot ON / OFF control with server-side precondition checks.
 * OFF stops new trade entries only; active trades continue under strategy rules.
 */
@Service
public class BotControlService {

    private final BotRuntimeStateRepository runtimeStateRepository;
    private final ApiConnectionRepository apiConnectionRepository;
    private final OwnerDecisionGateRepository decisionGateRepository;
    private final UpdateLockService updateLockService;
    private final AuditEventService auditEventService;
    private final TradeBotProperties properties;

    public BotControlService(
            BotRuntimeStateRepository runtimeStateRepository,
            ApiConnectionRepository apiConnectionRepository,
            OwnerDecisionGateRepository decisionGateRepository,
            UpdateLockService updateLockService,
            AuditEventService auditEventService,
            TradeBotProperties properties
    ) {
        this.runtimeStateRepository = runtimeStateRepository;
        this.apiConnectionRepository = apiConnectionRepository;
        this.decisionGateRepository = decisionGateRepository;
        this.updateLockService = updateLockService;
        this.auditEventService = auditEventService;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public BotStateDto getBotState() {
        BotRuntimeStateEntity runtime = runtimeStateRepository.findById((short) 1)
                .orElseThrow(() -> new IllegalStateException("Missing bot_runtime_state."));
        return toDto(runtime);
    }

    @Transactional
    public BotStateDto turnBotOn(String actor) {
        BotRuntimeStateEntity runtime = runtimeStateRepository.findById((short) 1)
                .orElseThrow(() -> new IllegalStateException("Missing bot_runtime_state."));

        TradingEnvironment env = runtime.getActiveEnvironment();
        if (env.isLiveRealMoney()) {
            if (properties.live() == null || !properties.live().enabled()) {
                throw new IllegalStateException("Cannot turn Bot ON in LIVE: Live mode is disabled in configuration.");
            }
            long unconfirmed = decisionGateRepository.countByBlocksLiveTrueAndGateStatusNot("CONFIRMED_LIVE");
            if (unconfirmed > 0) {
                throw new IllegalStateException("Cannot turn Bot ON in LIVE: " + unconfirmed + " owner decision gate(s) remain unconfirmed.");
            }
        }

        ApiConnectionEntity conn = apiConnectionRepository.findByEnvironment(env)
                .orElseThrow(() -> new IllegalStateException(
                        "Cannot turn Bot ON: No Binance API connection configured for " + env + "."
                ));
        if (!"CONNECTED".equals(conn.getStatus()) || !conn.isCanTrade()) {
            throw new IllegalStateException(
                    "Cannot turn Bot ON: " + env + " Binance connection is " + conn.getStatus()
                            + " (must be CONNECTED with Spot trade permission)."
            );
        }

        if (!runtime.isBotEnabled()) {
            runtime.setBotEnabled(true);
            runtime.setGlobalOperationalState(OperationalState.RUNNING);
            runtime.setUpdatedAt(Instant.now());
            runtimeStateRepository.save(runtime);

            auditEventService.record(
                    "BOT_TURNED_ON",
                    env.name(),
                    null,
                    null,
                    null,
                    UUID.randomUUID(),
                    actor != null ? actor : "USER",
                    "OFF",
                    "ON",
                    "Bot turned ON in " + env,
                    "{}"
            );
        }
        return toDto(runtime);
    }

    @Transactional
    public BotStateDto turnBotOff(String actor) {
        BotRuntimeStateEntity runtime = runtimeStateRepository.findById((short) 1)
                .orElseThrow(() -> new IllegalStateException("Missing bot_runtime_state."));

        if (runtime.isBotEnabled()) {
            runtime.setBotEnabled(false);
            runtime.setGlobalOperationalState(OperationalState.PAUSED);
            runtime.setUpdatedAt(Instant.now());
            runtimeStateRepository.save(runtime);

            auditEventService.record(
                    "BOT_TURNED_OFF",
                    runtime.getActiveEnvironment().name(),
                    null,
                    null,
                    null,
                    UUID.randomUUID(),
                    actor != null ? actor : "USER",
                    "ON",
                    "OFF",
                    "Bot turned OFF; new entries stopped while existing active trades continue under strategy rules.",
                    "{}"
            );
        }
        return toDto(runtime);
    }

    @Transactional
    public BotStateDto switchEnvironment(TradingEnvironment targetEnvironment, String actor) {
        updateLockService.assertUnlocked("Cannot switch trading environment");
        BotRuntimeStateEntity runtime = runtimeStateRepository.findById((short) 1)
                .orElseThrow(() -> new IllegalStateException("Missing bot_runtime_state."));

        if (targetEnvironment.isLiveRealMoney()) {
            if (properties.live() == null || !properties.live().enabled()) {
                throw new IllegalStateException("Cannot switch to LIVE: Live mode is disabled in configuration.");
            }
            long unconfirmed = decisionGateRepository.countByBlocksLiveTrueAndGateStatusNot("CONFIRMED_LIVE");
            if (unconfirmed > 0) {
                throw new IllegalStateException("Cannot switch to LIVE: " + unconfirmed + " owner decision gate(s) remain unconfirmed.");
            }
        }

        TradingEnvironment prev = runtime.getActiveEnvironment();
        if (prev != targetEnvironment) {
            runtime.setActiveEnvironment(targetEnvironment);
            runtime.setUpdatedAt(Instant.now());
            runtimeStateRepository.save(runtime);

            auditEventService.record(
                    "ENVIRONMENT_SWITCHED",
                    targetEnvironment.name(),
                    null,
                    null,
                    null,
                    UUID.randomUUID(),
                    actor != null ? actor : "USER",
                    prev.name(),
                    targetEnvironment.name(),
                    "Active trading environment switched from " + prev + " to " + targetEnvironment,
                    "{}"
            );
        }
        return toDto(runtime);
    }

    private static BotStateDto toDto(BotRuntimeStateEntity runtime) {
        return new BotStateDto(
                runtime.isBotEnabled(),
                runtime.getActiveEnvironment().name(),
                runtime.getGlobalOperationalState().name(),
                runtime.getUpdatedAt()
        );
    }

    public record BotStateDto(
            boolean botEnabled,
            String activeEnvironment,
            String globalOperationalState,
            Instant updatedAt
    ) {}
}
