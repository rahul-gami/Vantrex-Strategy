package com.tradebotai.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "market_snapshot")
@IdClass(MarketSnapshotId.class)
public class MarketSnapshotEntity {

    @Id
    @Column(nullable = false, length = 24)
    private String environment;

    @Id
    @Column(nullable = false, length = 32)
    private String symbol;

    @Column(name = "last_price", precision = 36, scale = 18)
    private BigDecimal lastPrice;

    @Column(name = "price_change_24h_pct", precision = 16, scale = 6)
    private BigDecimal priceChange24hPct;

    @Column(name = "quote_volume_24h_usdt", precision = 36, scale = 18)
    private BigDecimal quoteVolume24hUsdt;

    @Column(name = "best_bid", precision = 36, scale = 18)
    private BigDecimal bestBid;

    @Column(name = "best_ask", precision = 36, scale = 18)
    private BigDecimal bestAsk;

    @Column(name = "spread_pct", precision = 16, scale = 6)
    private BigDecimal spreadPct;

    @Column(name = "executable_depth_usdt", precision = 36, scale = 18)
    private BigDecimal executableDepthUsdt;

    @Column(name = "volatility_metric", precision = 16, scale = 6)
    private BigDecimal volatilityMetric;

    @Column(name = "exchange_status", length = 24)
    private String exchangeStatus;

    @Column(name = "all_4_levels_filter_pass", nullable = false)
    private boolean all4LevelsFilterPass;

    @Column(nullable = false)
    private boolean eligible;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "exclusion_reasons_json", nullable = false, columnDefinition = "jsonb")
    private String exclusionReasonsJson = "[]";

    @Column(name = "priority_rank")
    private Integer priorityRank;

    @Column(name = "in_top3", nullable = false)
    private boolean inTop3;

    @Column(name = "market_timestamp")
    private Instant marketTimestamp;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt = Instant.now();

    @Column(name = "config_version", nullable = false)
    private int configVersion = 1;

    public String getEnvironment() { return environment; }
    public void setEnvironment(String environment) { this.environment = environment; }
    public String getSymbol() { return symbol; }
    public void setSymbol(String symbol) { this.symbol = symbol; }
    public BigDecimal getLastPrice() { return lastPrice; }
    public void setLastPrice(BigDecimal lastPrice) { this.lastPrice = lastPrice; }
    public BigDecimal getPriceChange24hPct() { return priceChange24hPct; }
    public void setPriceChange24hPct(BigDecimal priceChange24hPct) { this.priceChange24hPct = priceChange24hPct; }
    public BigDecimal getQuoteVolume24hUsdt() { return quoteVolume24hUsdt; }
    public void setQuoteVolume24hUsdt(BigDecimal quoteVolume24hUsdt) { this.quoteVolume24hUsdt = quoteVolume24hUsdt; }
    public BigDecimal getBestBid() { return bestBid; }
    public void setBestBid(BigDecimal bestBid) { this.bestBid = bestBid; }
    public BigDecimal getBestAsk() { return bestAsk; }
    public void setBestAsk(BigDecimal bestAsk) { this.bestAsk = bestAsk; }
    public BigDecimal getSpreadPct() { return spreadPct; }
    public void setSpreadPct(BigDecimal spreadPct) { this.spreadPct = spreadPct; }
    public BigDecimal getExecutableDepthUsdt() { return executableDepthUsdt; }
    public void setExecutableDepthUsdt(BigDecimal executableDepthUsdt) { this.executableDepthUsdt = executableDepthUsdt; }
    public BigDecimal getVolatilityMetric() { return volatilityMetric; }
    public void setVolatilityMetric(BigDecimal volatilityMetric) { this.volatilityMetric = volatilityMetric; }
    public String getExchangeStatus() { return exchangeStatus; }
    public void setExchangeStatus(String exchangeStatus) { this.exchangeStatus = exchangeStatus; }
    public boolean isAll4LevelsFilterPass() { return all4LevelsFilterPass; }
    public void setAll4LevelsFilterPass(boolean all4LevelsFilterPass) { this.all4LevelsFilterPass = all4LevelsFilterPass; }
    public boolean isEligible() { return eligible; }
    public void setEligible(boolean eligible) { this.eligible = eligible; }
    public String getExclusionReasonsJson() { return exclusionReasonsJson; }
    public void setExclusionReasonsJson(String exclusionReasonsJson) { this.exclusionReasonsJson = exclusionReasonsJson; }
    public Integer getPriorityRank() { return priorityRank; }
    public void setPriorityRank(Integer priorityRank) { this.priorityRank = priorityRank; }
    public boolean isInTop3() { return inTop3; }
    public void setInTop3(boolean inTop3) { this.inTop3 = inTop3; }
    public Instant getMarketTimestamp() { return marketTimestamp; }
    public void setMarketTimestamp(Instant marketTimestamp) { this.marketTimestamp = marketTimestamp; }
    public Instant getReceivedAt() { return receivedAt; }
    public void setReceivedAt(Instant receivedAt) { this.receivedAt = receivedAt; }
    public int getConfigVersion() { return configVersion; }
    public void setConfigVersion(int configVersion) { this.configVersion = configVersion; }
}
