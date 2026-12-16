package com.tradebotai.persistence.repo;

import com.tradebotai.persistence.entity.ExchangeOrderEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExchangeOrderRepository extends JpaRepository<ExchangeOrderEntity, UUID> {
    Optional<ExchangeOrderEntity> findByOrderIntentId(UUID orderIntentId);
    Optional<ExchangeOrderEntity> findByEnvironmentAndSymbolAndExchangeOrderId(
            String environment,
            String symbol,
            Long exchangeOrderId
    );
    List<ExchangeOrderEntity> findByTradeIdOrderByTransactTimeAsc(UUID tradeId);
}
