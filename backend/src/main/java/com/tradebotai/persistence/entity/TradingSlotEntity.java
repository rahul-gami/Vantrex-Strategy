package com.tradebotai.persistence.entity;

import com.tradebotai.domain.enums.SlotStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "trading_slot")
public class TradingSlotEntity {

    @Id
    @Column(name = "slot_number", columnDefinition = "smallint")
    private Short slotNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private SlotStatus status = SlotStatus.EMPTY;

    @Column(name = "current_trade_id")
    private UUID currentTradeId;

    @Column(name = "blocked_reason", columnDefinition = "text")
    private String blockedReason;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @Version
    @Column(nullable = false)
    private Long version = 0L;

    public Short getSlotNumber() { return slotNumber; }
    public void setSlotNumber(Short slotNumber) { this.slotNumber = slotNumber; }
    public SlotStatus getStatus() { return status; }
    public void setStatus(SlotStatus status) { this.status = status; }
    public UUID getCurrentTradeId() { return currentTradeId; }
    public void setCurrentTradeId(UUID currentTradeId) { this.currentTradeId = currentTradeId; }
    public String getBlockedReason() { return blockedReason; }
    public void setBlockedReason(String blockedReason) { this.blockedReason = blockedReason; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
