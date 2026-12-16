package com.tradebotai.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "strategy_config")
public class StrategyConfigEntity {

    @Id
    private UUID id;

    @Column(name = "version_number", nullable = false, unique = true)
    private int versionNumber;

    @Column(name = "level1_amount_usdt", nullable = false, precision = 36, scale = 18)
    private BigDecimal level1AmountUsdt;

    @Column(name = "multiplier_l1", nullable = false)
    private int multiplierL1 = 1;

    @Column(name = "multiplier_l2", nullable = false)
    private int multiplierL2 = 3;

    @Column(name = "multiplier_l3", nullable = false)
    private int multiplierL3 = 9;

    @Column(name = "multiplier_l4", nullable = false)
    private int multiplierL4 = 27;

    @Column(name = "buy_drop_pct", nullable = false, precision = 10, scale = 6)
    private BigDecimal buyDropPct = new BigDecimal("5.000000");

    @Column(name = "profit_target_pct", nullable = false, precision = 10, scale = 6)
    private BigDecimal profitTargetPct = new BigDecimal("5.000000");

    @Column(name = "profit_target_basis", nullable = false, length = 32)
    private String profitTargetBasis = "UNCONFIRMED";

    @Column(name = "emergency_drop_pct", nullable = false, precision = 10, scale = 6)
    private BigDecimal emergencyDropPct = new BigDecimal("5.000000");

    @Column(name = "fee_reserve_multiplier", nullable = false, precision = 10, scale = 4)
    private BigDecimal feeReserveMultiplier = new BigDecimal("3.0000");

    @Column(name = "slippage_buffer_pct", nullable = false, precision = 10, scale = 6)
    private BigDecimal slippageBufferPct = BigDecimal.ZERO;

    @Column(name = "is_active", nullable = false)
    private boolean isActive;

    @Column(name = "created_by", nullable = false, length = 64)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public int getVersionNumber() { return versionNumber; }
    public void setVersionNumber(int versionNumber) { this.versionNumber = versionNumber; }
    public BigDecimal getLevel1AmountUsdt() { return level1AmountUsdt; }
    public void setLevel1AmountUsdt(BigDecimal level1AmountUsdt) { this.level1AmountUsdt = level1AmountUsdt; }
    public int getMultiplierL1() { return multiplierL1; }
    public void setMultiplierL1(int multiplierL1) { this.multiplierL1 = multiplierL1; }
    public int getMultiplierL2() { return multiplierL2; }
    public void setMultiplierL2(int multiplierL2) { this.multiplierL2 = multiplierL2; }
    public int getMultiplierL3() { return multiplierL3; }
    public void setMultiplierL3(int multiplierL3) { this.multiplierL3 = multiplierL3; }
    public int getMultiplierL4() { return multiplierL4; }
    public void setMultiplierL4(int multiplierL4) { this.multiplierL4 = multiplierL4; }
    public BigDecimal getBuyDropPct() { return buyDropPct; }
    public void setBuyDropPct(BigDecimal buyDropPct) { this.buyDropPct = buyDropPct; }
    public BigDecimal getProfitTargetPct() { return profitTargetPct; }
    public void setProfitTargetPct(BigDecimal profitTargetPct) { this.profitTargetPct = profitTargetPct; }
    public String getProfitTargetBasis() { return profitTargetBasis; }
    public void setProfitTargetBasis(String profitTargetBasis) { this.profitTargetBasis = profitTargetBasis; }
    public BigDecimal getEmergencyDropPct() { return emergencyDropPct; }
    public void setEmergencyDropPct(BigDecimal emergencyDropPct) { this.emergencyDropPct = emergencyDropPct; }
    public BigDecimal getFeeReserveMultiplier() { return feeReserveMultiplier; }
    public void setFeeReserveMultiplier(BigDecimal feeReserveMultiplier) { this.feeReserveMultiplier = feeReserveMultiplier; }
    public BigDecimal getSlippageBufferPct() { return slippageBufferPct; }
    public void setSlippageBufferPct(BigDecimal slippageBufferPct) { this.slippageBufferPct = slippageBufferPct; }
    public boolean isActive() { return isActive; }
    public void setActive(boolean active) { isActive = active; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
