package com.tradebotai.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "trade")
public class TradeEntity {

    @Id
    private UUID id;

    @Column(name = "slot_number", nullable = false, columnDefinition = "smallint")
    private Short slotNumber;

    @Column(nullable = false, length = 24)
    private String environment;

    @Column(nullable = false, length = 32)
    private String symbol;

    @Column(name = "strategy_config_id", nullable = false)
    private UUID strategyConfigId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "strategy_snapshot_json", nullable = false, columnDefinition = "jsonb")
    private String strategySnapshotJson;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "current_level_reached", nullable = false, columnDefinition = "smallint")
    private Short currentLevelReached = 0;

    @Column(name = "level1_fill_price", precision = 36, scale = 18)
    private BigDecimal level1FillPrice;

    @Column(name = "level2_fill_price", precision = 36, scale = 18)
    private BigDecimal level2FillPrice;

    @Column(name = "level3_fill_price", precision = 36, scale = 18)
    private BigDecimal level3FillPrice;

    @Column(name = "level4_fill_price", precision = 36, scale = 18)
    private BigDecimal level4FillPrice;

    @Column(name = "next_buy_trigger_price", precision = 36, scale = 18)
    private BigDecimal nextBuyTriggerPrice;

    @Column(name = "next_buy_basis_price", precision = 36, scale = 18)
    private BigDecimal nextBuyBasisPrice;

    @Column(name = "total_buy_quote_cost", nullable = false, precision = 36, scale = 18)
    private BigDecimal totalBuyQuoteCost = BigDecimal.ZERO;

    @Column(name = "total_base_acquired", nullable = false, precision = 36, scale = 18)
    private BigDecimal totalBaseAcquired = BigDecimal.ZERO;

    @Column(name = "total_base_sold", nullable = false, precision = 36, scale = 18)
    private BigDecimal totalBaseSold = BigDecimal.ZERO;

    @Column(name = "weighted_avg_buy_price", precision = 36, scale = 18)
    private BigDecimal weightedAvgBuyPrice;

    @Column(name = "profit_exit_trigger_price", precision = 36, scale = 18)
    private BigDecimal profitExitTriggerPrice;

    @Column(name = "emergency_exit_trigger_price", precision = 36, scale = 18)
    private BigDecimal emergencyExitTriggerPrice;

    @Column(name = "total_sell_quote_proceeds", nullable = false, precision = 36, scale = 18)
    private BigDecimal totalSellQuoteProceeds = BigDecimal.ZERO;

    @Column(name = "total_fees_usdt", nullable = false, precision = 36, scale = 18)
    private BigDecimal totalFeesUsdt = BigDecimal.ZERO;

    @Column(name = "gross_pnl_usdt", precision = 36, scale = 18)
    private BigDecimal grossPnlUsdt;

    @Column(name = "net_pnl_usdt", precision = 36, scale = 18)
    private BigDecimal netPnlUsdt;

    @Column(name = "exit_reason", length = 32)
    private String exitReason;

    @Column(name = "reconciliation_status", nullable = false, length = 32)
    private String reconciliationStatus = "PENDING";

    @Column(name = "last_event_summary", columnDefinition = "text")
    private String lastEventSummary;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt = Instant.now();

    @Column(name = "completed_at")
    private Instant completedAt;

    @Version
    @Column(nullable = false)
    private Long version = 0L;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public Short getSlotNumber() { return slotNumber; }
    public void setSlotNumber(Short slotNumber) { this.slotNumber = slotNumber; }
    public String getEnvironment() { return environment; }
    public void setEnvironment(String environment) { this.environment = environment; }
    public String getSymbol() { return symbol; }
    public void setSymbol(String symbol) { this.symbol = symbol; }
    public UUID getStrategyConfigId() { return strategyConfigId; }
    public void setStrategyConfigId(UUID strategyConfigId) { this.strategyConfigId = strategyConfigId; }
    public String getStrategySnapshotJson() { return strategySnapshotJson; }
    public void setStrategySnapshotJson(String strategySnapshotJson) { this.strategySnapshotJson = strategySnapshotJson; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Short getCurrentLevelReached() { return currentLevelReached; }
    public void setCurrentLevelReached(Short currentLevelReached) { this.currentLevelReached = currentLevelReached; }
    public BigDecimal getLevel1FillPrice() { return level1FillPrice; }
    public void setLevel1FillPrice(BigDecimal level1FillPrice) { this.level1FillPrice = level1FillPrice; }
    public BigDecimal getLevel2FillPrice() { return level2FillPrice; }
    public void setLevel2FillPrice(BigDecimal level2FillPrice) { this.level2FillPrice = level2FillPrice; }
    public BigDecimal getLevel3FillPrice() { return level3FillPrice; }
    public void setLevel3FillPrice(BigDecimal level3FillPrice) { this.level3FillPrice = level3FillPrice; }
    public BigDecimal getLevel4FillPrice() { return level4FillPrice; }
    public void setLevel4FillPrice(BigDecimal level4FillPrice) { this.level4FillPrice = level4FillPrice; }
    public BigDecimal getNextBuyTriggerPrice() { return nextBuyTriggerPrice; }
    public void setNextBuyTriggerPrice(BigDecimal nextBuyTriggerPrice) { this.nextBuyTriggerPrice = nextBuyTriggerPrice; }
    public BigDecimal getNextBuyBasisPrice() { return nextBuyBasisPrice; }
    public void setNextBuyBasisPrice(BigDecimal nextBuyBasisPrice) { this.nextBuyBasisPrice = nextBuyBasisPrice; }
    public BigDecimal getTotalBuyQuoteCost() { return totalBuyQuoteCost; }
    public void setTotalBuyQuoteCost(BigDecimal totalBuyQuoteCost) { this.totalBuyQuoteCost = totalBuyQuoteCost; }
    public BigDecimal getTotalBaseAcquired() { return totalBaseAcquired; }
    public void setTotalBaseAcquired(BigDecimal totalBaseAcquired) { this.totalBaseAcquired = totalBaseAcquired; }
    public BigDecimal getTotalBaseSold() { return totalBaseSold; }
    public void setTotalBaseSold(BigDecimal totalBaseSold) { this.totalBaseSold = totalBaseSold; }
    public BigDecimal getWeightedAvgBuyPrice() { return weightedAvgBuyPrice; }
    public void setWeightedAvgBuyPrice(BigDecimal weightedAvgBuyPrice) { this.weightedAvgBuyPrice = weightedAvgBuyPrice; }
    public BigDecimal getProfitExitTriggerPrice() { return profitExitTriggerPrice; }
    public void setProfitExitTriggerPrice(BigDecimal profitExitTriggerPrice) { this.profitExitTriggerPrice = profitExitTriggerPrice; }
    public BigDecimal getEmergencyExitTriggerPrice() { return emergencyExitTriggerPrice; }
    public void setEmergencyExitTriggerPrice(BigDecimal emergencyExitTriggerPrice) { this.emergencyExitTriggerPrice = emergencyExitTriggerPrice; }
    public BigDecimal getTotalSellQuoteProceeds() { return totalSellQuoteProceeds; }
    public void setTotalSellQuoteProceeds(BigDecimal totalSellQuoteProceeds) { this.totalSellQuoteProceeds = totalSellQuoteProceeds; }
    public BigDecimal getTotalFeesUsdt() { return totalFeesUsdt; }
    public void setTotalFeesUsdt(BigDecimal totalFeesUsdt) { this.totalFeesUsdt = totalFeesUsdt; }
    public BigDecimal getGrossPnlUsdt() { return grossPnlUsdt; }
    public void setGrossPnlUsdt(BigDecimal grossPnlUsdt) { this.grossPnlUsdt = grossPnlUsdt; }
    public BigDecimal getNetPnlUsdt() { return netPnlUsdt; }
    public void setNetPnlUsdt(BigDecimal netPnlUsdt) { this.netPnlUsdt = netPnlUsdt; }
    public String getExitReason() { return exitReason; }
    public void setExitReason(String exitReason) { this.exitReason = exitReason; }
    public String getReconciliationStatus() { return reconciliationStatus; }
    public void setReconciliationStatus(String reconciliationStatus) { this.reconciliationStatus = reconciliationStatus; }
    public String getLastEventSummary() { return lastEventSummary; }
    public void setLastEventSummary(String lastEventSummary) { this.lastEventSummary = lastEventSummary; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
