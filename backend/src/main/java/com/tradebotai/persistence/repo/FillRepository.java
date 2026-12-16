package com.tradebotai.persistence.repo;

import com.tradebotai.persistence.entity.FillEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FillRepository extends JpaRepository<FillEntity, UUID> {
    List<FillEntity> findByTradeIdOrderByFillTimeAsc(UUID tradeId);
    Optional<FillEntity> findByEnvironmentAndSymbolAndBinanceTradeId(
            String environment,
            String symbol,
            Long binanceTradeId
    );
}
