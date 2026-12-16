package com.tradebotai.persistence.repo;

import com.tradebotai.persistence.entity.AccountBalanceSnapshotEntity;
import com.tradebotai.persistence.entity.CapitalReservationEntity;
import com.tradebotai.persistence.entity.ExchangeOrderEntity;
import com.tradebotai.persistence.entity.FillEntity;
import com.tradebotai.persistence.entity.StrategyConfigEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StrategyConfigRepository extends JpaRepository<StrategyConfigEntity, UUID> {
    Optional<StrategyConfigEntity> findFirstByIsActiveTrue();
    Optional<StrategyConfigEntity> findTopByOrderByVersionNumberDesc();
}
