package com.tradebotai.persistence.repo;

import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.persistence.entity.ApiConnectionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ApiConnectionRepository extends JpaRepository<ApiConnectionEntity, UUID> {
    Optional<ApiConnectionEntity> findByEnvironment(TradingEnvironment environment);
}
