package com.tradebotai.persistence.repo;

import com.tradebotai.persistence.entity.OutboxActionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OutboxActionRepository extends JpaRepository<OutboxActionEntity, UUID> {
    long countByStatusIn(Collection<String> statuses);
    Optional<OutboxActionEntity> findFirstByAggregateIdAndActionTypeAndStatusIn(
            UUID aggregateId,
            String actionType,
            Collection<String> statuses
    );
    List<OutboxActionEntity> findByStatusInAndNextRetryAtLessThanEqualOrderByCreatedAtAsc(
            Collection<String> statuses,
            Instant now
    );
}
