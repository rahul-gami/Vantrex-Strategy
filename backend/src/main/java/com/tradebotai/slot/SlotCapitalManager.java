package com.tradebotai.slot;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradebotai.accounting.AccountBalanceService;
import com.tradebotai.domain.enums.SlotStatus;
import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.monitoring.AuditEventService;
import com.tradebotai.persistence.entity.CapitalReservationEntity;
import com.tradebotai.persistence.entity.MarketSnapshotEntity;
import com.tradebotai.persistence.entity.MarketSnapshotId;
import com.tradebotai.persistence.entity.StrategyConfigEntity;
import com.tradebotai.persistence.entity.TradeEntity;
import com.tradebotai.persistence.entity.TradingSlotEntity;
import com.tradebotai.persistence.repo.CapitalReservationRepository;
import com.tradebotai.persistence.repo.MarketSnapshotRepository;
import com.tradebotai.persistence.repo.StrategyConfigRepository;
import com.tradebotai.persistence.repo.TradeRepository;
import com.tradebotai.persistence.repo.TradingSlotRepository;
import com.tradebotai.strategy.FourLevelStrategyEngine;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Section 6 & 8.4: Manages the 3 independent active trading slots and full 40X + 3x fee capital reservations.
 * Never allows a 4th active trade or duplicate active symbol.
 */
@Service
public class SlotCapitalManager {

    private final TradingSlotRepository slotRepository;
    private final TradeRepository tradeRepository;
    private final CapitalReservationRepository reservationRepository;
    private final StrategyConfigRepository strategyConfigRepository;
    private final MarketSnapshotRepository marketSnapshotRepository;
    private final AccountBalanceService balanceService;
    private final FourLevelStrategyEngine strategyEngine;
    private final AuditEventService auditEventService;
    private final ObjectMapper objectMapper;

    public SlotCapitalManager(
            TradingSlotRepository slotRepository,
            TradeRepository tradeRepository,
            CapitalReservationRepository reservationRepository,
            StrategyConfigRepository strategyConfigRepository,
            MarketSnapshotRepository marketSnapshotRepository,
            AccountBalanceService balanceService,
            FourLevelStrategyEngine strategyEngine,
            AuditEventService auditEventService,
            ObjectMapper objectMapper
    ) {
        this.slotRepository = slotRepository;
        this.tradeRepository = tradeRepository;
        this.reservationRepository = reservationRepository;
        this.strategyConfigRepository = strategyConfigRepository;
        this.marketSnapshotRepository = marketSnapshotRepository;
        this.balanceService = balanceService;
        this.strategyEngine = strategyEngine;
        this.auditEventService = auditEventService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public List<SlotCardDto> listSlotCards(TradingEnvironment environment) {
        List<TradingSlotEntity> slots = slotRepository.findAllByOrderBySlotNumberAsc();
        return slots.stream().map(slot -> toSlotCard(slot, environment)).toList();
    }

    /**
     * Atomically reserves a free slot (1..3) and full 40X + 3x fee capital for a new trade.
     */
    @Transactional
    public TradeEntity allocateSlotAndReserveCapital(TradingEnvironment environment, String symbol) {
        List<TradingSlotEntity> slots = slotRepository.findAllByOrderBySlotNumberAsc();
        TradingSlotEntity freeSlot = slots.stream()
                .filter(s -> s.getStatus() == SlotStatus.EMPTY && s.getCurrentTradeId() == null)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Entry blocked: all 3 trading slots are occupied."));

        boolean duplicate = tradeRepository.findByCompletedAtIsNullAndStatusNot("ABORTED_BEFORE_FILL").stream()
                .anyMatch(t -> environment.name().equals(t.getEnvironment()) && symbol.equalsIgnoreCase(t.getSymbol()));
        if (duplicate) {
            throw new IllegalStateException("Entry blocked: " + symbol + " already has an active trade.");
        }

        StrategyConfigEntity strategy = strategyConfigRepository.findFirstByIsActiveTrue()
                .orElseThrow(() -> new IllegalStateException("No active strategy configuration."));
        FourLevelStrategyEngine.LevelBreakdown breakdown = strategyEngine.calculateBreakdown(
                strategy.getLevel1AmountUsdt(), FourLevelStrategyEngine.DEFAULT_SPOT_FEE_RATE
        );

        AccountBalanceService.BalanceOverviewDto balance = balanceService.getLatestOverview(environment);
        if (balance.unallocatedUsdt().compareTo(breakdown.totalRequiredReservationUsdt()) < 0) {
            throw new IllegalStateException(
                    "Entry blocked: unallocated USDT (" + balance.unallocatedUsdt().toPlainString()
                            + ") is below required full slot reservation ("
                            + breakdown.totalRequiredReservationUsdt().toPlainString() + " USDT)."
            );
        }

        Instant now = Instant.now();
        UUID tradeId = UUID.randomUUID();

        TradeEntity trade = new TradeEntity();
        trade.setId(tradeId);
        trade.setSlotNumber(freeSlot.getSlotNumber());
        trade.setEnvironment(environment.name());
        trade.setSymbol(symbol);
        trade.setStrategyConfigId(strategy.getId());
        trade.setStrategySnapshotJson(toSnapshotJson(strategy, breakdown));
        trade.setStatus("ENTERING");
        trade.setCurrentLevelReached((short) 0);
        trade.setLastEventSummary("Slot " + freeSlot.getSlotNumber() + " reserved for " + symbol + "; Level 1 buy pending.");
        trade.setStartedAt(now);
        tradeRepository.save(trade);

        CapitalReservationEntity reservation = new CapitalReservationEntity();
        reservation.setId(UUID.randomUUID());
        reservation.setTradeId(tradeId);
        reservation.setSlotNumber(freeSlot.getSlotNumber());
        reservation.setEnvironment(environment.name());
        reservation.setPrincipalReservedUsdt(breakdown.totalPrincipalUsdt());
        reservation.setFeeReserveUsdt(breakdown.feeReserve3xUsdt());
        reservation.setSlippageBufferUsdt(BigDecimal.ZERO);
        reservation.setTotalReservedUsdt(breakdown.totalRequiredReservationUsdt());
        reservation.setStatus("RESERVED");
        reservation.setCreatedAt(now);
        reservationRepository.save(reservation);

        freeSlot.setStatus(SlotStatus.BUY_PENDING);
        freeSlot.setCurrentTradeId(tradeId);
        freeSlot.setBlockedReason(null);
        freeSlot.setUpdatedAt(now);
        slotRepository.save(freeSlot);

        auditEventService.record(
                "SLOT_ALLOCATED",
                environment.name(),
                tradeId,
                freeSlot.getSlotNumber(),
                null,
                UUID.randomUUID(),
                "ENGINE",
                "EMPTY",
                "BUY_PENDING",
                "Allocated Slot " + freeSlot.getSlotNumber() + " to " + symbol + " with full reservation "
                        + breakdown.totalRequiredReservationUsdt().toPlainString() + " USDT",
                "{}"
        );

        return trade;
    }

    private SlotCardDto toSlotCard(TradingSlotEntity slot, TradingEnvironment environment) {
        if (slot.getCurrentTradeId() == null) {
            return new SlotCardDto(
                    slot.getSlotNumber(),
                    slot.getStatus().name(),
                    null,
                    null,
                    0,
                    null,
                    null,
                    null,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    null,
                    null,
                    slot.getBlockedReason(),
                    "Slot is empty and ready for eligible Top 3 candidate.",
                    slot.getUpdatedAt()
            );
        }

        Optional<TradeEntity> tradeOpt = tradeRepository.findById(slot.getCurrentTradeId());
        if (tradeOpt.isEmpty()) {
            return new SlotCardDto(
                    slot.getSlotNumber(),
                    slot.getStatus().name(),
                    slot.getCurrentTradeId(),
                    null,
                    0,
                    null,
                    null,
                    null,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    null,
                    null,
                    slot.getBlockedReason(),
                    "Trade record pending.",
                    slot.getUpdatedAt()
            );
        }

        TradeEntity trade = tradeOpt.get();
        BigDecimal reservedTotal = reservationRepository.findByTradeId(trade.getId())
                .map(CapitalReservationEntity::getTotalReservedUsdt)
                .orElse(BigDecimal.ZERO);

        BigDecimal currentPrice = marketSnapshotRepository
                .findById(new MarketSnapshotId(environment.name(), trade.getSymbol()))
                .map(MarketSnapshotEntity::getLastPrice)
                .orElse(null);

        BigDecimal unrealizedPnl = null;
        if (currentPrice != null && trade.getWeightedAvgBuyPrice() != null
                && trade.getTotalBaseAcquired().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal remainingBase = trade.getTotalBaseAcquired().subtract(trade.getTotalBaseSold()).max(BigDecimal.ZERO);
            BigDecimal currentVal = remainingBase.multiply(currentPrice);
            BigDecimal remainingCostBasis = remainingBase.multiply(trade.getWeightedAvgBuyPrice());
            unrealizedPnl = currentVal.subtract(remainingCostBasis);
        }

        return new SlotCardDto(
                slot.getSlotNumber(),
                slot.getStatus().name(),
                trade.getId(),
                trade.getSymbol(),
                trade.getCurrentLevelReached(),
                trade.getNextBuyTriggerPrice(),
                trade.getNextBuyBasisPrice(),
                trade.getWeightedAvgBuyPrice(),
                trade.getTotalBuyQuoteCost(),
                reservedTotal,
                currentPrice,
                unrealizedPnl,
                slot.getBlockedReason(),
                trade.getLastEventSummary(),
                slot.getUpdatedAt()
        );
    }

    private String toSnapshotJson(StrategyConfigEntity strategy, FourLevelStrategyEngine.LevelBreakdown breakdown) {
        try {
            return objectMapper.writeValueAsString(Map.of(
                    "versionNumber", strategy.getVersionNumber(),
                    "level1AmountUsdt", strategy.getLevel1AmountUsdt(),
                    "totalPrincipal40xUsdt", breakdown.totalPrincipalUsdt(),
                    "feeReserve3xUsdt", breakdown.feeReserve3xUsdt()
            ));
        } catch (JsonProcessingException ex) {
            return "{}";
        }
    }

    public record SlotCardDto(
            int slotNumber,
            String status,
            UUID tradeId,
            String symbol,
            int currentLevelReached,
            BigDecimal nextBuyTriggerPrice,
            BigDecimal nextBuyBasisPrice,
            BigDecimal weightedAvgBuyPrice,
            BigDecimal deployedInvestmentUsdt,
            BigDecimal reservedUsdt,
            BigDecimal currentPrice,
            BigDecimal unrealizedPnlUsdt,
            String blockedReason,
            String lastEventSummary,
            Instant updatedAt
    ) {}
}
