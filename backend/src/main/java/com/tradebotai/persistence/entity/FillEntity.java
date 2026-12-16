package com.tradebotai.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "fill")
public class FillEntity {

    @Id
    private UUID id;

    @Column(name = "exchange_order_pk", nullable = false)
    private UUID exchangeOrderPk;

    @Column(name = "trade_id", nullable = false)
    private UUID tradeId;

    @Column(nullable = false, length = 24)
    private String environment;

    @Column(name = "binance_trade_id", nullable = false)
    private Long binanceTradeId;

    @Column(nullable = false, length = 32)
    private String symbol;

    @Column(nullable = false, length = 8)
    private String side;

    @Column(nullable = false, precision = 36, scale = 18)
    private BigDecimal price;

    @Column(nullable = false, precision = 36, scale = 18)
    private BigDecimal quantity;

    @Column(name = "quote_amount", nullable = false, precision = 36, scale = 18)
    private BigDecimal quoteAmount;

    @Column(nullable = false, precision = 36, scale = 18)
    private BigDecimal commission = BigDecimal.ZERO;

    @Column(name = "commission_asset", nullable = false, length = 20)
    private String commissionAsset;

    @Column(name = "commission_usdt_equivalent", nullable = false, precision = 36, scale = 18)
    private BigDecimal commissionUsdtEquivalent = BigDecimal.ZERO;

    @Column(name = "conversion_rate", precision = 36, scale = 18)
    private BigDecimal conversionRate;

    @Column(name = "conversion_source", length = 64)
    private String conversionSource;

    @Column(name = "conversion_timestamp")
    private Instant conversionTimestamp;

    @Column(name = "is_maker", nullable = false)
    private boolean isMaker;

    @Column(name = "fill_time", nullable = false)
    private Instant fillTime;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt = Instant.now();

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getExchangeOrderPk() { return exchangeOrderPk; }
    public void setExchangeOrderPk(UUID exchangeOrderPk) { this.exchangeOrderPk = exchangeOrderPk; }
    public UUID getTradeId() { return tradeId; }
    public void setTradeId(UUID tradeId) { this.tradeId = tradeId; }
    public String getEnvironment() { return environment; }
    public void setEnvironment(String environment) { this.environment = environment; }
    public Long getBinanceTradeId() { return binanceTradeId; }
    public void setBinanceTradeId(Long binanceTradeId) { this.binanceTradeId = binanceTradeId; }
    public String getSymbol() { return symbol; }
    public void setSymbol(String symbol) { this.symbol = symbol; }
    public String getSide() { return side; }
    public void setSide(String side) { this.side = side; }
    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal price) { this.price = price; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public BigDecimal getQuoteAmount() { return quoteAmount; }
    public void setQuoteAmount(BigDecimal quoteAmount) { this.quoteAmount = quoteAmount; }
    public BigDecimal getCommission() { return commission; }
    public void setCommission(BigDecimal commission) { this.commission = commission; }
    public String getCommissionAsset() { return commissionAsset; }
    public void setCommissionAsset(String commissionAsset) { this.commissionAsset = commissionAsset; }
    public BigDecimal getCommissionUsdtEquivalent() { return commissionUsdtEquivalent; }
    public void setCommissionUsdtEquivalent(BigDecimal commissionUsdtEquivalent) { this.commissionUsdtEquivalent = commissionUsdtEquivalent; }
    public BigDecimal getConversionRate() { return conversionRate; }
    public void setConversionRate(BigDecimal conversionRate) { this.conversionRate = conversionRate; }
    public String getConversionSource() { return conversionSource; }
    public void setConversionSource(String conversionSource) { this.conversionSource = conversionSource; }
    public Instant getConversionTimestamp() { return conversionTimestamp; }
    public void setConversionTimestamp(Instant conversionTimestamp) { this.conversionTimestamp = conversionTimestamp; }
    public boolean isMaker() { return isMaker; }
    public void setMaker(boolean maker) { isMaker = maker; }
    public Instant getFillTime() { return fillTime; }
    public void setFillTime(Instant fillTime) { this.fillTime = fillTime; }
    public Instant getRecordedAt() { return recordedAt; }
    public void setRecordedAt(Instant recordedAt) { this.recordedAt = recordedAt; }
}
