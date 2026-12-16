package com.tradebotai.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "account_balance_snapshot")
public class AccountBalanceSnapshotEntity {

    @Id
    private UUID id;

    @Column(nullable = false, length = 24)
    private String environment;

    @Column(name = "exchange_free_usdt", nullable = false, precision = 36, scale = 18)
    private BigDecimal exchangeFreeUsdt;

    @Column(name = "exchange_locked_usdt", nullable = false, precision = 36, scale = 18)
    private BigDecimal exchangeLockedUsdt;

    @Column(name = "exchange_total_usdt", nullable = false, precision = 36, scale = 18)
    private BigDecimal exchangeTotalUsdt;

    @Column(name = "bot_reserved_usdt", nullable = false, precision = 36, scale = 18)
    private BigDecimal botReservedUsdt;

    @Column(name = "bot_active_investment_usdt", nullable = false, precision = 36, scale = 18)
    private BigDecimal botActiveInvestmentUsdt;

    @Column(name = "unallocated_usdt", nullable = false, precision = 36, scale = 18)
    private BigDecimal unallocatedUsdt;

    @Column(name = "external_discrepancy", nullable = false)
    private boolean externalDiscrepancy;

    @Column(name = "discrepancy_message", columnDefinition = "text")
    private String discrepancyMessage;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "non_usdt_assets_json", nullable = false, columnDefinition = "jsonb")
    private String nonUsdtAssetsJson = "[]";

    @Column(name = "observed_at", nullable = false)
    private Instant observedAt = Instant.now();

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getEnvironment() { return environment; }
    public void setEnvironment(String environment) { this.environment = environment; }
    public BigDecimal getExchangeFreeUsdt() { return exchangeFreeUsdt; }
    public void setExchangeFreeUsdt(BigDecimal exchangeFreeUsdt) { this.exchangeFreeUsdt = exchangeFreeUsdt; }
    public BigDecimal getExchangeLockedUsdt() { return exchangeLockedUsdt; }
    public void setExchangeLockedUsdt(BigDecimal exchangeLockedUsdt) { this.exchangeLockedUsdt = exchangeLockedUsdt; }
    public BigDecimal getExchangeTotalUsdt() { return exchangeTotalUsdt; }
    public void setExchangeTotalUsdt(BigDecimal exchangeTotalUsdt) { this.exchangeTotalUsdt = exchangeTotalUsdt; }
    public BigDecimal getBotReservedUsdt() { return botReservedUsdt; }
    public void setBotReservedUsdt(BigDecimal botReservedUsdt) { this.botReservedUsdt = botReservedUsdt; }
    public BigDecimal getBotActiveInvestmentUsdt() { return botActiveInvestmentUsdt; }
    public void setBotActiveInvestmentUsdt(BigDecimal botActiveInvestmentUsdt) { this.botActiveInvestmentUsdt = botActiveInvestmentUsdt; }
    public BigDecimal getUnallocatedUsdt() { return unallocatedUsdt; }
    public void setUnallocatedUsdt(BigDecimal unallocatedUsdt) { this.unallocatedUsdt = unallocatedUsdt; }
    public boolean isExternalDiscrepancy() { return externalDiscrepancy; }
    public void setExternalDiscrepancy(boolean externalDiscrepancy) { this.externalDiscrepancy = externalDiscrepancy; }
    public String getDiscrepancyMessage() { return discrepancyMessage; }
    public void setDiscrepancyMessage(String discrepancyMessage) { this.discrepancyMessage = discrepancyMessage; }
    public String getNonUsdtAssetsJson() { return nonUsdtAssetsJson; }
    public void setNonUsdtAssetsJson(String nonUsdtAssetsJson) { this.nonUsdtAssetsJson = nonUsdtAssetsJson; }
    public Instant getObservedAt() { return observedAt; }
    public void setObservedAt(Instant observedAt) { this.observedAt = observedAt; }
}
