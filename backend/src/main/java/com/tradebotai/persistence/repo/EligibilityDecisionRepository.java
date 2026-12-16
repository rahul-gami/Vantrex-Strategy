package com.tradebotai.persistence.repo;

import com.tradebotai.persistence.entity.EligibilityDecisionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EligibilityDecisionRepository extends JpaRepository<EligibilityDecisionEntity, Long> {
    List<EligibilityDecisionEntity> findTop50ByEnvironmentAndSymbolOrderByEvaluatedAtDesc(String environment, String symbol);
}
