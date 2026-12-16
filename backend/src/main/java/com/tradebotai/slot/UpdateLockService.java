package com.tradebotai.slot;

import com.tradebotai.domain.enums.SlotStatus;
import com.tradebotai.persistence.entity.BotRuntimeStateEntity;
import com.tradebotai.persistence.entity.TradingSlotEntity;
import com.tradebotai.persistence.repo.BotRuntimeStateRepository;
import com.tradebotai.persistence.repo.OrderIntentRepository;
import com.tradebotai.persistence.repo.OutboxActionRepository;
import com.tradebotai.persistence.repo.TradeRepository;
import com.tradebotai.persistence.repo.TradingSlotRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Enforces mandatory backend locks for API Credential updates (Section 3.3)
 * and Build Strategy edits (Section 8.2).
 */
@Service
public class UpdateLockService {

    private static final List<String> UNRESOLVED_INTENT_STATES = List.of(
            "CREATED", "DISPATCHING", "SUBMITTED", "PARTIALLY_FILLED", "CANCELLING", "UNKNOWN_OUTCOME"
    );
    private static final List<String> UNRESOLVED_OUTBOX_STATES = List.of(
            "PENDING", "IN_PROGRESS", "RETRY_WAIT"
    );

    private final BotRuntimeStateRepository runtimeStateRepository;
    private final TradingSlotRepository tradingSlotRepository;
    private final TradeRepository tradeRepository;
    private final OrderIntentRepository orderIntentRepository;
    private final OutboxActionRepository outboxActionRepository;

    public UpdateLockService(
            BotRuntimeStateRepository runtimeStateRepository,
            TradingSlotRepository tradingSlotRepository,
            TradeRepository tradeRepository,
            OrderIntentRepository orderIntentRepository,
            OutboxActionRepository outboxActionRepository
    ) {
        this.runtimeStateRepository = runtimeStateRepository;
        this.tradingSlotRepository = tradingSlotRepository;
        this.tradeRepository = tradeRepository;
        this.orderIntentRepository = orderIntentRepository;
        this.outboxActionRepository = outboxActionRepository;
    }

    @Transactional(readOnly = true)
    public LockEvaluation evaluateLock(String operationLabel) {
        BotRuntimeStateEntity runtime = runtimeStateRepository.findById((short) 1)
                .orElseThrow(() -> new IllegalStateException("Missing bot_runtime_state"));

        if (runtime.isBotEnabled()) {
            return new LockEvaluation(
                    false,
                    "Cannot " + operationLabel + ": Bot is currently ON. Turn Bot OFF first."
            );
        }

        List<TradingSlotEntity> slots = tradingSlotRepository.findAllByOrderBySlotNumberAsc();
        for (TradingSlotEntity slot : slots) {
            if (slot.getStatus() != SlotStatus.EMPTY || slot.getCurrentTradeId() != null) {
                return new LockEvaluation(
                        false,
                        "Cannot " + operationLabel + ": Slot " + slot.getSlotNumber()
                                + " is " + slot.getStatus() + " (must be EMPTY)."
                );
            }
        }

        long activeTrades = tradeRepository.findByCompletedAtIsNullAndStatusNot("ABORTED_BEFORE_FILL").size();
        if (activeTrades > 0) {
            return new LockEvaluation(
                    false,
                    "Cannot " + operationLabel + ": " + activeTrades + " trade(s) still active or pending reconciliation."
            );
        }

        long unresolvedIntents = orderIntentRepository.countByStateIn(UNRESOLVED_INTENT_STATES);
        if (unresolvedIntents > 0) {
            return new LockEvaluation(
                    false,
                    "Cannot " + operationLabel + ": " + unresolvedIntents + " unresolved order intent(s) pending."
            );
        }

        long pendingOutbox = outboxActionRepository.countByStatusIn(UNRESOLVED_OUTBOX_STATES);
        if (pendingOutbox > 0) {
            return new LockEvaluation(
                    false,
                    "Cannot " + operationLabel + ": " + pendingOutbox + " background recovery/execution task(s) pending."
            );
        }

        return new LockEvaluation(true, null);
    }

    public void assertUnlocked(String operationLabel) {
        LockEvaluation eval = evaluateLock(operationLabel);
        if (!eval.unlocked()) {
            throw new IllegalStateException(eval.blockingReason());
        }
    }

    public record LockEvaluation(boolean unlocked, String blockingReason) {}
}
