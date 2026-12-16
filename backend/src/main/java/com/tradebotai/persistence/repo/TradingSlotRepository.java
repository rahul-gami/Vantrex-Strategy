package com.tradebotai.persistence.repo;

import com.tradebotai.domain.enums.SlotStatus;
import com.tradebotai.persistence.entity.TradingSlotEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface TradingSlotRepository extends JpaRepository<TradingSlotEntity, Short> {
    List<TradingSlotEntity> findAllByOrderBySlotNumberAsc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM TradingSlotEntity s WHERE s.slotNumber = :slotNumber")
    Optional<TradingSlotEntity> findByIdForUpdate(@Param("slotNumber") Short slotNumber);

    long countByStatusNot(SlotStatus status);
}
