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
@Table(name = "exchange_order")
public class ExchangeOrderEntity {

    @Id
    private UUID id;

    @Column(name = "order_intent_id", nullable = false, unique = true)
    private UUID orderIntentId;

    @Column(name = "trade_id", nullable = false)
    private UUID tradeId;

    @Column(nullable = false, length = 24)
    private String environment;

    @Column(name = "exchange_order_id", nullable = false)
    private Long exchangeOrderId;

    @Column(name = "client_order_id", nullable = false, length = 36)
    private String clientOrderId;

    @Column(nullable = false, length = 32)
    private String symbol;

    @Column(nullable = false, length = 8)
    private String side;

    @Column(name = "order_type", nullable = false, length = 24)
    private String orderType;

    @Column(name = "exchange_status", nullable = false, length = 32)
    private String exchangeStatus;

    @Column(name = "orig_qty", nullable = false, precision = 36, scale = 18)
    private BigDecimal origQty = BigDecimal.ZERO;

    @Column(name = "executed_qty", nullable = false, precision = 36, scale = 18)
    private BigDecimal executedQty = BigDecimal.ZERO;

    @Column(name = "cummulative_quote_qty", nullable = false, precision = 36, scale = 18)
    private BigDecimal cummulativeQuoteQty = BigDecimal.ZERO;

    @Column(name = "avg_fill_price", precision = 36, scale = 18)
    private BigDecimal avgFillPrice;

    @Column(name = "transact_time")
    private Instant transactTime;

    @Column(name = "last_reconciled_at", nullable = false)
    private Instant lastReconciledAt = Instant.now();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_response_json", nullable = false, columnDefinition = "jsonb")
    private String rawResponseJson = "{}";

    @Version
    @Column(nullable = false)
    private Long version = 0L;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getOrderIntentId() { return orderIntentId; }
    public void setOrderIntentId(UUID orderIntentId) { this.orderIntentId = orderIntentId; }
    public UUID getTradeId() { return tradeId; }
    public void setTradeId(UUID tradeId) { this.tradeId = tradeId; }
    public String getEnvironment() { return environment; }
    public void setEnvironment(String environment) { this.environment = environment; }
    public Long getExchangeOrderId() { return exchangeOrderId; }
    public void setExchangeOrderId(Long exchangeOrderId) { this.exchangeOrderId = exchangeOrderId; }
    public String getClientOrderId() { return clientOrderId; }
    public void setClientOrderId(String clientOrderId) { this.clientOrderId = clientOrderId; }
    public String getSymbol() { return symbol; }
    public void setSymbol(String symbol) { this.symbol = symbol; }
    public String getSide() { return side; }
    public void setSide(String side) { this.side = side; }
    public String getOrderType() { return orderType; }
    public void setOrderType(String orderType) { this.orderType = orderType; }
    public String getExchangeStatus() { return exchangeStatus; }
    public void setExchangeStatus(String exchangeStatus) { this.exchangeStatus = exchangeStatus; }
    public BigDecimal getOrigQty() { return origQty; }
    public void setOrigQty(BigDecimal origQty) { this.origQty = origQty; }
    public BigDecimal getExecutedQty() { return executedQty; }
    public void setExecutedQty(BigDecimal executedQty) { this.executedQty = executedQty; }
    public BigDecimal getCummulativeQuoteQty() { return cummulativeQuoteQty; }
    public void setCummulativeQuoteQty(BigDecimal cummulativeQuoteQty) { this.cummulativeQuoteQty = cummulativeQuoteQty; }
    public BigDecimal getAvgFillPrice() { return avgFillPrice; }
    public void setAvgFillPrice(BigDecimal avgFillPrice) { this.avgFillPrice = avgFillPrice; }
    public Instant getTransactTime() { return transactTime; }
    public void setTransactTime(Instant transactTime) { this.transactTime = transactTime; }
    public Instant getLastReconciledAt() { return lastReconciledAt; }
    public void setLastReconciledAt(Instant lastReconciledAt) { this.lastReconciledAt = lastReconciledAt; }
    public String getRawResponseJson() { return rawResponseJson; }
    public void setRawResponseJson(String rawResponseJson) { this.rawResponseJson = rawResponseJson; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
