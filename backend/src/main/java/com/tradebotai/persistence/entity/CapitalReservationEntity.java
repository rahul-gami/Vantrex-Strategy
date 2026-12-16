package com.tradebotai.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "capital_reservation")
public class CapitalReservationEntity {

    @Id
    private UUID id;

    @Column(name = "trade_id", nullable = false, unique = true)
    private UUID tradeId;

    @Column(name = "slot_number", nullable = false, columnDefinition = "smallint")
    private Short slotNumber;

    @Column(nullable = false, length = 24)
    private String environment;

    @Column(name = "principal_reserved_usdt", nullable = false, precision = 36, scale = 18)
    private BigDecimal principalReservedUsdt;

    @Column(name = "fee_reserve_usdt", nullable = false, precision = 36, scale = 18)
    private BigDecimal feeReserveUsdt;

    @Column(name = "slippage_buffer_usdt", nullable = false, precision = 36, scale = 18)
    private BigDecimal slippageBufferUsdt = BigDecimal.ZERO;

    @Column(name = "total_reserved_usdt", nullable = false, precision = 36, scale = 18)
    private BigDecimal totalReservedUsdt;

    @Column(name = "deployed_principal_usdt", nullable = false, precision = 36, scale = 18)
    private BigDecimal deployedPrincipalUsdt = BigDecimal.ZERO;

    @Column(name = "actual_fees_usdt", nullable = false, precision = 36, scale = 18)
    private BigDecimal actualFeesUsdt = BigDecimal.ZERO;

    @Column(name = "released_usdt", nullable = false, precision = 36, scale = 18)
    private BigDecimal releasedUsdt = BigDecimal.ZERO;

    @Column(nullable = false, length = 32)
    private String status = "RESERVED";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "released_at")
    private Instant releasedAt;

    @Version
    @Column(nullable = false)
    private Long version = 0L;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getTradeId() { return tradeId; }
    public void setTradeId(UUID tradeId) { this.tradeId = tradeId; }
    public Short getSlotNumber() { return slotNumber; }
    public void setSlotNumber(Short slotNumber) { this.slotNumber = slotNumber; }
    public String getEnvironment() { return environment; }
    public void setEnvironment(String environment) { this.environment = environment; }
    public BigDecimal getPrincipalReservedUsdt() { return principalReservedUsdt; }
    public void setPrincipalReservedUsdt(BigDecimal principalReservedUsdt) { this.principalReservedUsdt = principalReservedUsdt; }
    public BigDecimal getFeeReserveUsdt() { return feeReserveUsdt; }
    public void setFeeReserveUsdt(BigDecimal feeReserveUsdt) { this.feeReserveUsdt = feeReserveUsdt; }
    public BigDecimal getSlippageBufferUsdt() { return slippageBufferUsdt; }
    public void setSlippageBufferUsdt(BigDecimal slippageBufferUsdt) { this.slippageBufferUsdt = slippageBufferUsdt; }
    public BigDecimal getTotalReservedUsdt() { return totalReservedUsdt; }
    public void setTotalReservedUsdt(BigDecimal totalReservedUsdt) { this.totalReservedUsdt = totalReservedUsdt; }
    public BigDecimal getDeployedPrincipalUsdt() { return deployedPrincipalUsdt; }
    public void setDeployedPrincipalUsdt(BigDecimal deployedPrincipalUsdt) { this.deployedPrincipalUsdt = deployedPrincipalUsdt; }
    public BigDecimal getActualFeesUsdt() { return actualFeesUsdt; }
    public void setActualFeesUsdt(BigDecimal actualFeesUsdt) { this.actualFeesUsdt = actualFeesUsdt; }
    public BigDecimal getReleasedUsdt() { return releasedUsdt; }
    public void setReleasedUsdt(BigDecimal releasedUsdt) { this.releasedUsdt = releasedUsdt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getReleasedAt() { return releasedAt; }
    public void setReleasedAt(Instant releasedAt) { this.releasedAt = releasedAt; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
