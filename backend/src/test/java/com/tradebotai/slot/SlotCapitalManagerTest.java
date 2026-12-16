package com.tradebotai.slot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradebotai.accounting.AccountBalanceService;
import com.tradebotai.domain.enums.SlotStatus;
import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.monitoring.AuditEventService;
import com.tradebotai.persistence.entity.AccountBalanceSnapshotEntity;
import com.tradebotai.persistence.entity.CapitalReservationEntity;
import com.tradebotai.persistence.entity.StrategyConfigEntity;
import com.tradebotai.persistence.entity.TradeEntity;
import com.tradebotai.persistence.entity.TradingSlotEntity;
import com.tradebotai.persistence.repo.AccountBalanceSnapshotRepository;
import com.tradebotai.persistence.repo.CapitalReservationRepository;
import com.tradebotai.persistence.repo.MarketSnapshotRepository;
import com.tradebotai.persistence.repo.StrategyConfigRepository;
import com.tradebotai.persistence.repo.TradeEventRepository;
import com.tradebotai.persistence.repo.TradeRepository;
import com.tradebotai.persistence.repo.TradingSlotRepository;
import com.tradebotai.strategy.FourLevelStrategyEngine;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SlotCapitalManagerTest {

    @Test
    void reservesFull40xPlus3xFeeOnFreeSlotAndBlocksWhenInsufficientOrFull() {
        StrategyConfigEntity strategy = new StrategyConfigEntity();
        strategy.setId(UUID.randomUUID());
        strategy.setVersionNumber(1);
        strategy.setLevel1AmountUsdt(new BigDecimal("100")); // 4024.00 required

        AccountBalanceSnapshotEntity balSnap = new AccountBalanceSnapshotEntity();
        balSnap.setEnvironment("SPOT_TESTNET");
        balSnap.setExchangeTotalUsdt(new BigDecimal("5000"));
        balSnap.setExchangeFreeUsdt(new BigDecimal("5000"));
        balSnap.setExchangeLockedUsdt(BigDecimal.ZERO);
        balSnap.setBotReservedUsdt(BigDecimal.ZERO);
        balSnap.setBotActiveInvestmentUsdt(BigDecimal.ZERO);
        balSnap.setUnallocatedUsdt(new BigDecimal("5000"));
        balSnap.setObservedAt(Instant.now());

        SlotCapitalManager manager = createManager(
                List.of(slot(1, SlotStatus.EMPTY, null), slot(2, SlotStatus.EMPTY, null), slot(3, SlotStatus.EMPTY, null)),
                List.of(),
                strategy,
                balSnap
        );

        TradeEntity created = manager.allocateSlotAndReserveCapital(TradingEnvironment.SPOT_TESTNET, "SOLUSDT");
        assertThat(created.getSlotNumber()).isEqualTo((short) 1);
        assertThat(created.getSymbol()).isEqualTo("SOLUSDT");

        // Insufficient unallocated USDT (4000 < 4024) must block entry
        balSnap.setExchangeFreeUsdt(new BigDecimal("4000"));
        balSnap.setUnallocatedUsdt(new BigDecimal("4000"));
        assertThatThrownBy(() -> manager.allocateSlotAndReserveCapital(TradingEnvironment.SPOT_TESTNET, "XRPUSDT"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("below required full slot reservation");

        // All 3 slots full must block 4th trade
        balSnap.setExchangeFreeUsdt(new BigDecimal("10000"));
        balSnap.setUnallocatedUsdt(new BigDecimal("10000"));
        SlotCapitalManager fullManager = createManager(
                List.of(
                        slot(1, SlotStatus.ACTIVE, UUID.randomUUID()),
                        slot(2, SlotStatus.ACTIVE, UUID.randomUUID()),
                        slot(3, SlotStatus.ACTIVE, UUID.randomUUID())
                ),
                List.of(),
                strategy,
                balSnap
        );
        assertThatThrownBy(() -> fullManager.allocateSlotAndReserveCapital(TradingEnvironment.SPOT_TESTNET, "ADAUSDT"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("all 3 trading slots are occupied");
    }

    @Test
    void blocksDuplicateActiveSymbolAcrossSlots() {
        StrategyConfigEntity strategy = new StrategyConfigEntity();
        strategy.setId(UUID.randomUUID());
        strategy.setVersionNumber(1);
        strategy.setLevel1AmountUsdt(new BigDecimal("100"));

        TradeEntity existing = new TradeEntity();
        existing.setEnvironment("SPOT_TESTNET");
        existing.setSymbol("SOLUSDT");

        AccountBalanceSnapshotEntity balSnap = new AccountBalanceSnapshotEntity();
        balSnap.setUnallocatedUsdt(new BigDecimal("10000"));

        SlotCapitalManager manager = createManager(
                List.of(slot(1, SlotStatus.ACTIVE, UUID.randomUUID()), slot(2, SlotStatus.EMPTY, null), slot(3, SlotStatus.EMPTY, null)),
                List.of(existing),
                strategy,
                balSnap
        );

        assertThatThrownBy(() -> manager.allocateSlotAndReserveCapital(TradingEnvironment.SPOT_TESTNET, "SOLUSDT"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already has an active trade");
    }

    private static SlotCapitalManager createManager(
            List<TradingSlotEntity> slots,
            List<TradeEntity> activeTrades,
            StrategyConfigEntity strategy,
            AccountBalanceSnapshotEntity balSnap
    ) {
        TradingSlotRepository slotRepo = proxy(TradingSlotRepository.class, (m, a) ->
                "findAllByOrderBySlotNumberAsc".equals(m) ? slots : (a != null && a.length > 0 ? a[0] : null));
        TradeRepository tradeRepo = proxy(TradeRepository.class, (m, a) ->
                "findByCompletedAtIsNullAndStatusNot".equals(m) ? activeTrades : (a != null && a.length > 0 ? a[0] : null));
        List<CapitalReservationEntity> savedReservations = new ArrayList<>();
        CapitalReservationRepository resRepo = proxy(CapitalReservationRepository.class, (m, a) -> switch (m) {
            case "findByEnvironmentAndStatusIn" -> savedReservations;
            case "save" -> {
                CapitalReservationEntity r = (CapitalReservationEntity) a[0];
                savedReservations.removeIf(x -> x.getId().equals(r.getId()));
                savedReservations.add(r);
                yield r;
            }
            default -> a != null && a.length > 0 ? a[0] : null;
        });
        StrategyConfigRepository stratRepo = proxy(StrategyConfigRepository.class, (m, a) ->
                "findFirstByIsActiveTrue".equals(m) ? Optional.of(strategy) : Optional.empty());
        MarketSnapshotRepository snapRepo = proxy(MarketSnapshotRepository.class, (m, a) -> Optional.empty());
        AccountBalanceSnapshotRepository balRepo = proxy(AccountBalanceSnapshotRepository.class, (m, a) ->
                "findTopByEnvironmentOrderByObservedAtDesc".equals(m) ? Optional.of(balSnap) : null);
        TradeEventRepository eventRepo = proxy(TradeEventRepository.class, (m, a) -> a != null && a.length > 0 ? a[0] : null);

        ObjectMapper mapper = new ObjectMapper();
        AccountBalanceService balService = new AccountBalanceService(balRepo, resRepo, mapper);
        AuditEventService auditService = new AuditEventService(eventRepo);

        return new SlotCapitalManager(
                slotRepo, tradeRepo, resRepo, stratRepo, snapRepo, balService,
                new FourLevelStrategyEngine(), auditService, mapper
        );
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> iface, java.util.function.BiFunction<String, Object[], Object> handler) {
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[]{iface},
                (p, m, a) -> handler.apply(m.getName(), a)
        );
    }

    private static TradingSlotEntity slot(int num, SlotStatus status, UUID tradeId) {
        TradingSlotEntity s = new TradingSlotEntity();
        s.setSlotNumber((short) num);
        s.setStatus(status);
        s.setCurrentTradeId(tradeId);
        return s;
    }
}
