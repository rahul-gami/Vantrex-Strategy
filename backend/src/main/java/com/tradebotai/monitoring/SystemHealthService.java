package com.tradebotai.monitoring;

import com.tradebotai.config.TradeBotProperties;
import com.tradebotai.persistence.entity.BotRuntimeStateEntity;
import com.tradebotai.persistence.entity.OwnerDecisionGateEntity;
import com.tradebotai.persistence.entity.SystemHealthEntity;
import com.tradebotai.persistence.repo.BotRuntimeStateRepository;
import com.tradebotai.persistence.repo.OwnerDecisionGateRepository;
import com.tradebotai.persistence.repo.SystemHealthRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class SystemHealthService {

    private final JdbcTemplate jdbcTemplate;
    private final SystemHealthRepository systemHealthRepository;
    private final BotRuntimeStateRepository botRuntimeStateRepository;
    private final OwnerDecisionGateRepository ownerDecisionGateRepository;
    private final TradeBotProperties properties;

    public SystemHealthService(
            JdbcTemplate jdbcTemplate,
            SystemHealthRepository systemHealthRepository,
            BotRuntimeStateRepository botRuntimeStateRepository,
            OwnerDecisionGateRepository ownerDecisionGateRepository,
            TradeBotProperties properties
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.systemHealthRepository = systemHealthRepository;
        this.botRuntimeStateRepository = botRuntimeStateRepository;
        this.ownerDecisionGateRepository = ownerDecisionGateRepository;
        this.properties = properties;
    }

    @Transactional
    public SystemHealthSnapshot captureSystemHealth() {
        Instant now = Instant.now();
        long startNanos = System.nanoTime();
        boolean dbUp = false;
        long dbLatencyMs = -1L;
        String dbError = null;

        try {
            Integer probe = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            dbUp = Integer.valueOf(1).equals(probe);
            dbLatencyMs = (System.nanoTime() - startNanos) / 1_000_000L;
        } catch (Exception ex) {
            dbError = ex.getClass().getSimpleName();
        }

        final boolean finalDbUp = dbUp;
        final long finalDbLatencyMs = dbLatencyMs;
        final String finalDbError = dbError;

        SystemHealthEntity dbHealth = systemHealthRepository.findById("DATABASE")
                .orElseGet(() -> {
                    SystemHealthEntity e = new SystemHealthEntity();
                    e.setComponent("DATABASE");
                    return e;
                });
        dbHealth.setStatus(finalDbUp ? "UP" : "DOWN");
        dbHealth.setLatencyMs(finalDbLatencyMs >= 0 ? finalDbLatencyMs : null);
        if (finalDbUp) {
            dbHealth.setLastSuccessAt(now);
            dbHealth.setErrorCode(null);
            dbHealth.setErrorMessage(null);
        } else {
            dbHealth.setErrorCode("DB_PROBE_FAILED");
            dbHealth.setErrorMessage(finalDbError);
        }
        dbHealth.setObservedAt(now);
        systemHealthRepository.save(dbHealth);

        List<ComponentHealthDto> components = systemHealthRepository.findAllByOrderByComponentAsc()
                .stream()
                .map(e -> new ComponentHealthDto(
                        e.getComponent(),
                        e.getStatus(),
                        e.getLastSuccessAt(),
                        e.getLatencyMs(),
                        e.getErrorCode(),
                        e.getErrorMessage(),
                        e.getObservedAt()
                ))
                .toList();

        BotRuntimeStateEntity runtime = botRuntimeStateRepository.findById((short) 1)
                .orElseThrow(() -> new IllegalStateException("Missing singleton bot_runtime_state row"));

        List<OwnerDecisionGateEntity> gates = ownerDecisionGateRepository.findAllByOrderByCategoryAscDecisionKeyAsc();
        long unconfirmedLiveGates = gates.stream()
                .filter(g -> g.isBlocksLive() && !"CONFIRMED_LIVE".equals(g.getGateStatus()))
                .count();

        boolean liveConfigEnabled = properties.live() != null && properties.live().enabled();

        return new SystemHealthSnapshot(
                finalDbUp ? "UP" : "DOWN",
                runtime.isBotEnabled(),
                runtime.getActiveEnvironment().name(),
                runtime.getGlobalOperationalState().name(),
                liveConfigEnabled && unconfirmedLiveGates == 0,
                unconfirmedLiveGates,
                now,
                components
        );
    }

    public record ComponentHealthDto(
            String component,
            String status,
            Instant lastSuccessAt,
            Long latencyMs,
            String errorCode,
            String errorMessage,
            Instant observedAt
    ) {
    }

    public record SystemHealthSnapshot(
            String overallStatus,
            boolean botEnabled,
            String activeEnvironment,
            String globalOperationalState,
            boolean liveReady,
            long unconfirmedLiveGateCount,
            Instant observedAt,
            List<ComponentHealthDto> components
    ) {
    }
}
