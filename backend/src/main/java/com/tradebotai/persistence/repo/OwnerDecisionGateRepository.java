package com.tradebotai.persistence.repo;

import com.tradebotai.persistence.entity.OwnerDecisionGateEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OwnerDecisionGateRepository extends JpaRepository<OwnerDecisionGateEntity, String> {
    List<OwnerDecisionGateEntity> findAllByOrderByCategoryAscDecisionKeyAsc();

    long countByBlocksLiveTrueAndGateStatusNot(String gateStatus);
}
