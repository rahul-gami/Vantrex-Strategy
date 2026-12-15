package com.tradebotai.persistence.repo;

import com.tradebotai.persistence.entity.TradeEventEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TradeEventRepository extends JpaRepository<TradeEventEntity, Long> {
    Page<TradeEventEntity> findAllByOrderByCreatedAtDescIdDesc(Pageable pageable);
}
