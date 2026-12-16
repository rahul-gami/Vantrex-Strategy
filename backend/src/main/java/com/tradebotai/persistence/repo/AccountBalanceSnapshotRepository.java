package com.tradebotai.persistence.repo;

import com.tradebotai.persistence.entity.AccountBalanceSnapshotEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface AccountBalanceSnapshotRepository extends JpaRepository<AccountBalanceSnapshotEntity, UUID> {
    Optional<AccountBalanceSnapshotEntity> findTopByEnvironmentOrderByObservedAtDesc(String environment);
}
