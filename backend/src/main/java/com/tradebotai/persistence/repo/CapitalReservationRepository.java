package com.tradebotai.persistence.repo;

import com.tradebotai.persistence.entity.CapitalReservationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CapitalReservationRepository extends JpaRepository<CapitalReservationEntity, UUID> {
    Optional<CapitalReservationEntity> findByTradeId(UUID tradeId);
    List<CapitalReservationEntity> findByEnvironmentAndStatusIn(String environment, Collection<String> statuses);
}
