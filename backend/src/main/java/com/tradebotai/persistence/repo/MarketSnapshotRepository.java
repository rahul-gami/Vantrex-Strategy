package com.tradebotai.persistence.repo;

import com.tradebotai.persistence.entity.MarketSnapshotEntity;
import com.tradebotai.persistence.entity.MarketSnapshotId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MarketSnapshotRepository extends JpaRepository<MarketSnapshotEntity, MarketSnapshotId> {
    List<MarketSnapshotEntity> findByEnvironmentOrderByEligibleDescPriorityRankAscSymbolAsc(String environment);

    List<MarketSnapshotEntity> findByEnvironmentAndEligibleTrueOrderByPriorityRankAsc(String environment);

    List<MarketSnapshotEntity> findByEnvironmentAndInTop3TrueOrderByPriorityRankAsc(String environment);
}
