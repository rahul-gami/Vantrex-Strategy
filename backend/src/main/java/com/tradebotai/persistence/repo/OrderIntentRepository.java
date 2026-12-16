package com.tradebotai.persistence.repo;

import com.tradebotai.persistence.entity.OrderIntentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderIntentRepository extends JpaRepository<OrderIntentEntity, UUID> {
    Optional<OrderIntentEntity> findByClientOrderId(String clientOrderId);
    Optional<OrderIntentEntity> findByIdempotencyKey(String idempotencyKey);
    List<OrderIntentEntity> findByTradeIdOrderByCreatedAtAsc(UUID tradeId);
    List<OrderIntentEntity> findByStateIn(Collection<String> states);
    long countByStateIn(Collection<String> states);
}
