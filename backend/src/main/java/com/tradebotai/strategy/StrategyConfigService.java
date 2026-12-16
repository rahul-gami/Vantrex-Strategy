package com.tradebotai.strategy;

import com.tradebotai.monitoring.AuditEventService;
import com.tradebotai.persistence.entity.StrategyConfigEntity;
import com.tradebotai.persistence.repo.StrategyConfigRepository;
import com.tradebotai.slot.UpdateLockService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Section 8: Build Strategy management with mandatory edit lock (Bot OFF + all 3 slots EMPTY).
 * Saving a valid positive X is allowed regardless of current account balance (Section 8.3).
 */
@Service
public class StrategyConfigService {

    private final StrategyConfigRepository strategyConfigRepository;
    private final FourLevelStrategyEngine strategyEngine;
    private final UpdateLockService updateLockService;
    private final AuditEventService auditEventService;

    public StrategyConfigService(
            StrategyConfigRepository strategyConfigRepository,
            FourLevelStrategyEngine strategyEngine,
            UpdateLockService updateLockService,
            AuditEventService auditEventService
    ) {
        this.strategyConfigRepository = strategyConfigRepository;
        this.strategyEngine = strategyEngine;
        this.updateLockService = updateLockService;
        this.auditEventService = auditEventService;
    }

    @Transactional(readOnly = true)
    public StrategyViewDto getCurrentStrategy() {
        StrategyConfigEntity active = strategyConfigRepository.findFirstByIsActiveTrue()
                .orElseThrow(() -> new IllegalStateException("No active strategy_config found."));
        UpdateLockService.LockEvaluation lock = updateLockService.evaluateLock("edit Build Strategy");
        return toDto(active, lock);
    }

    @Transactional
    public StrategyViewDto updateLevel1Amount(BigDecimal newLevel1AmountUsdt, String actor) {
        if (newLevel1AmountUsdt == null || newLevel1AmountUsdt.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Initial Level 1 amount X must be greater than zero USDT.");
        }
        updateLockService.assertUnlocked("edit Build Strategy");

        StrategyConfigEntity previous = strategyConfigRepository.findFirstByIsActiveTrue()
                .orElseThrow(() -> new IllegalStateException("No active strategy_config found."));

        int nextVersion = strategyConfigRepository.findTopByOrderByVersionNumberDesc()
                .map(s -> s.getVersionNumber() + 1)
                .orElse(previous.getVersionNumber() + 1);

        previous.setActive(false);
        strategyConfigRepository.saveAndFlush(previous);

        StrategyConfigEntity next = new StrategyConfigEntity();
        next.setId(UUID.randomUUID());
        next.setVersionNumber(nextVersion);
        next.setLevel1AmountUsdt(newLevel1AmountUsdt);
        next.setProfitTargetBasis(previous.getProfitTargetBasis());
        next.setSlippageBufferPct(previous.getSlippageBufferPct());
        next.setActive(true);
        next.setCreatedBy(actor != null ? actor : "USER");
        next.setCreatedAt(Instant.now());
        strategyConfigRepository.save(next);

        auditEventService.record(
                "STRATEGY_UPDATED",
                "SYSTEM",
                null,
                null,
                null,
                UUID.randomUUID(),
                actor != null ? actor : "USER",
                "v" + previous.getVersionNumber() + " X=" + previous.getLevel1AmountUsdt().toPlainString(),
                "v" + next.getVersionNumber() + " X=" + next.getLevel1AmountUsdt().toPlainString(),
                "Updated Build Strategy Level 1 amount X to " + newLevel1AmountUsdt.toPlainString() + " USDT (40X="
                        + newLevel1AmountUsdt.multiply(BigDecimal.valueOf(40)).toPlainString() + " USDT)",
                "{}"
        );

        return toDto(next, updateLockService.evaluateLock("edit Build Strategy"));
    }

    private StrategyViewDto toDto(StrategyConfigEntity entity, UpdateLockService.LockEvaluation lock) {
        FourLevelStrategyEngine.LevelBreakdown breakdown = strategyEngine.calculateBreakdown(
                entity.getLevel1AmountUsdt(), FourLevelStrategyEngine.DEFAULT_SPOT_FEE_RATE
        );
        return new StrategyViewDto(
                entity.getId(),
                entity.getVersionNumber(),
                entity.getLevel1AmountUsdt(),
                breakdown.level2Usdt(),
                breakdown.level3Usdt(),
                breakdown.level4Usdt(),
                breakdown.totalPrincipalUsdt(),
                breakdown.estimatedCycleFeesUsdt(),
                breakdown.feeReserve3xUsdt(),
                breakdown.totalRequiredReservationUsdt(),
                entity.getProfitTargetBasis(),
                lock.unlocked(),
                lock.blockingReason(),
                entity.getCreatedAt()
        );
    }

    public record StrategyViewDto(
            UUID id,
            int versionNumber,
            BigDecimal level1AmountUsdt,
            BigDecimal level2AmountUsdt,
            BigDecimal level3AmountUsdt,
            BigDecimal level4AmountUsdt,
            BigDecimal totalPrincipal40xUsdt,
            BigDecimal estimatedCycleFeesUsdt,
            BigDecimal feeReserve3xUsdt,
            BigDecimal totalRequiredReservationUsdt,
            String profitTargetBasis,
            boolean editAllowed,
            String editBlockedReason,
            Instant createdAt
    ) {}
}
