package com.tradebotai.slot;

import com.tradebotai.domain.enums.SlotStatus;
import com.tradebotai.persistence.entity.BotRuntimeStateEntity;
import com.tradebotai.persistence.entity.TradeEntity;
import com.tradebotai.persistence.entity.TradingSlotEntity;
import com.tradebotai.persistence.repo.BotRuntimeStateRepository;
import com.tradebotai.persistence.repo.OrderIntentRepository;
import com.tradebotai.persistence.repo.OutboxActionRepository;
import com.tradebotai.persistence.repo.TradeRepository;
import com.tradebotai.persistence.repo.TradingSlotRepository;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UpdateLockServiceTest {

    @Test
    void unlockedWhenBotOffAndAllThreeSlotsEmptyWithNoPendingWork() {
        UpdateLockService lockService = createService(false, defaultEmptySlots(), 0, 0L, 0L);

        UpdateLockService.LockEvaluation eval = lockService.evaluateLock("update API credentials");
        assertThat(eval.unlocked()).isTrue();
        assertThat(eval.blockingReason()).isNull();
    }

    @Test
    void blocksWhenBotIsOn() {
        UpdateLockService lockService = createService(true, defaultEmptySlots(), 0, 0L, 0L);

        assertThatThrownBy(() -> lockService.assertUnlocked("update API credentials"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Bot is currently ON");
    }

    @Test
    void blocksWhenAnySlotIsNotEmpty() {
        List<TradingSlotEntity> slots = List.of(
                slot(1, SlotStatus.EMPTY, null),
                slot(2, SlotStatus.ACTIVE, UUID.randomUUID()),
                slot(3, SlotStatus.EMPTY, null)
        );
        UpdateLockService lockService = createService(false, slots, 0, 0L, 0L);

        UpdateLockService.LockEvaluation eval = lockService.evaluateLock("update API credentials");
        assertThat(eval.unlocked()).isFalse();
        assertThat(eval.blockingReason()).contains("Slot 2 is ACTIVE");
    }

    @Test
    void blocksWhenUnresolvedOrderIntentOrOutboxPending() {
        UpdateLockService lockService = createService(false, defaultEmptySlots(), 0, 1L, 0L);

        UpdateLockService.LockEvaluation eval = lockService.evaluateLock("edit Build Strategy");
        assertThat(eval.unlocked()).isFalse();
        assertThat(eval.blockingReason()).contains("unresolved order intent");
    }

    private static UpdateLockService createService(
            boolean botEnabled,
            List<TradingSlotEntity> slots,
            int activeTradesCount,
            long unresolvedIntents,
            long pendingOutbox
    ) {
        BotRuntimeStateEntity runtime = new BotRuntimeStateEntity();
        runtime.setBotEnabled(botEnabled);

        BotRuntimeStateRepository runtimeRepo = proxy(BotRuntimeStateRepository.class, (method, args) ->
                "findById".equals(method) ? Optional.of(runtime) : null);

        TradingSlotRepository slotRepo = proxy(TradingSlotRepository.class, (method, args) ->
                "findAllByOrderBySlotNumberAsc".equals(method) ? slots : List.of());

        TradeRepository tradeRepo = proxy(TradeRepository.class, (method, args) ->
                "findByCompletedAtIsNullAndStatusNot".equals(method)
                        ? java.util.Collections.nCopies(activeTradesCount, new TradeEntity())
                        : List.of());

        OrderIntentRepository intentRepo = proxy(OrderIntentRepository.class, (method, args) ->
                "countByStateIn".equals(method) ? unresolvedIntents : 0L);

        OutboxActionRepository outboxRepo = proxy(OutboxActionRepository.class, (method, args) ->
                "countByStatusIn".equals(method) ? pendingOutbox : 0L);

        return new UpdateLockService(runtimeRepo, slotRepo, tradeRepo, intentRepo, outboxRepo);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> iface, java.util.function.BiFunction<String, Object[], Object> handler) {
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[]{iface},
                (p, m, a) -> handler.apply(m.getName(), a)
        );
    }

    private static List<TradingSlotEntity> defaultEmptySlots() {
        return List.of(
                slot(1, SlotStatus.EMPTY, null),
                slot(2, SlotStatus.EMPTY, null),
                slot(3, SlotStatus.EMPTY, null)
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
