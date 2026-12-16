package com.tradebotai.persistence.repo;

import com.tradebotai.persistence.entity.TradeEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TradeRepository extends JpaRepository<TradeEntity, UUID> {
    List<TradeEntity> findByCompletedAtIsNullAndStatusNot(String excludedStatus);

    Optional<TradeEntity> findByEnvironmentAndSymbolAndCompletedAtIsNullAndStatusNot(
            String environment,
            String symbol,
            String excludedStatus
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM TradeEntity t WHERE t.id = :id")
    Optional<TradeEntity> findByIdForUpdate(@Param("id") UUID id);

    Page<TradeEntity> findByCompletedAtIsNotNullOrderByCompletedAtDesc(Pageable pageable);

    List<TradeEntity> findByCompletedAtIsNotNullOrderByCompletedAtDesc();
}
