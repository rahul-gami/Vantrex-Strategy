package com.tradebotai.monitoring;

import com.tradebotai.persistence.entity.TradeEventEntity;
import com.tradebotai.persistence.repo.TradeEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Writes immutable append-only audit and trading events to trade_event.
 */
@Service
public class AuditEventService {

    private final TradeEventRepository tradeEventRepository;

    public AuditEventService(TradeEventRepository tradeEventRepository) {
        this.tradeEventRepository = tradeEventRepository;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public TradeEventEntity record(
            String eventType,
            String environment,
            UUID tradeId,
            Short slotNumber,
            UUID orderIntentId,
            UUID correlationId,
            String actor,
            String beforeState,
            String afterState,
            String message,
            String detailsJson
    ) {
        TradeEventEntity event = new TradeEventEntity();
        event.setEventType(eventType);
        event.setEnvironment(environment);
        event.setTradeId(tradeId);
        event.setSlotNumber(slotNumber);
        event.setOrderIntentId(orderIntentId);
        event.setCorrelationId(correlationId != null ? correlationId : UUID.randomUUID());
        event.setActor(actor);
        event.setBeforeState(beforeState);
        event.setAfterState(afterState);
        event.setMessage(message);
        event.setDetailsJson(detailsJson != null && !detailsJson.isBlank() ? detailsJson : "{}");
        event.setCreatedAt(Instant.now());
        return tradeEventRepository.save(event);
    }
}
