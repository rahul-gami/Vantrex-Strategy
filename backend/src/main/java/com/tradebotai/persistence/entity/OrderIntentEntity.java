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
@Table(name = "order_intent")
public class OrderIntentEntity {

    @Id
    private UUID id;

    @Column(name = "client_order_id", nullable = false, unique = true, length = 36)
    private String clientOrderId;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
    private String idempotencyKey;

    @Column(name = "trade_id", nullable = false)
    private UUID tradeId;

    @Column(name = "slot_number", nullable = false, columnDefinition = "smallint")
    private Short slotNumber;

    @Column(nullable = false, length = 24)
    private String environment;

    @Column(nullable = false, length = 32)
    private String symbol;

    @Column(name = "action_type", nullable = false, length = 32)
    private String actionType;

    @Column(nullable = false, length = 8)
    private String side;

    @Column(name = "order_type", nullable = false, length = 24)
    private String orderType;

    @Column(name = "requested_quote_qty", precision = 36, scale = 18)
    private BigDecimal requestedQuoteQty;

    @Column(name = "requested_base_qty", precision = 36, scale = 18)
    private BigDecimal requestedBaseQty;

    @Column(name = "limit_price", precision = 36, scale = 18)
    private BigDecimal limitPrice;

    @Column(nullable = false, length = 32)
    private String state;

    @Column(name = "failure_code", length = 64)
    private String failureCode;

    @Column(name = "failure_reason", columnDefinition = "text")
    private String failureReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "dispatched_at")
    private Instant dispatchedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Version
    @Column(nullable = false)
    private Long version = 0L;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getClientOrderId() { return clientOrderId; }
    public void setClientOrderId(String clientOrderId) { this.clientOrderId = clientOrderId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public UUID getTradeId() { return tradeId; }
    public void setTradeId(UUID tradeId) { this.tradeId = tradeId; }
    public Short getSlotNumber() { return slotNumber; }
    public void setSlotNumber(Short slotNumber) { this.slotNumber = slotNumber; }
    public String getEnvironment() { return environment; }
    public void setEnvironment(String environment) { this.environment = environment; }
    public String getSymbol() { return symbol; }
    public void setSymbol(String symbol) { this.symbol = symbol; }
    public String getActionType() { return actionType; }
    public void setActionType(String actionType) { this.actionType = actionType; }
    public String getSide() { return side; }
    public void setSide(String side) { this.side = side; }
    public String getOrderType() { return orderType; }
    public void setOrderType(String orderType) { this.orderType = orderType; }
    public BigDecimal getRequestedQuoteQty() { return requestedQuoteQty; }
    public void setRequestedQuoteQty(BigDecimal requestedQuoteQty) { this.requestedQuoteQty = requestedQuoteQty; }
    public BigDecimal getRequestedBaseQty() { return requestedBaseQty; }
    public void setRequestedBaseQty(BigDecimal requestedBaseQty) { this.requestedBaseQty = requestedBaseQty; }
    public BigDecimal getLimitPrice() { return limitPrice; }
    public void setLimitPrice(BigDecimal limitPrice) { this.limitPrice = limitPrice; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public String getFailureCode() { return failureCode; }
    public void setFailureCode(String failureCode) { this.failureCode = failureCode; }
    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getDispatchedAt() { return dispatchedAt; }
    public void setDispatchedAt(Instant dispatchedAt) { this.dispatchedAt = dispatchedAt; }
    public Instant getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(Instant resolvedAt) { this.resolvedAt = resolvedAt; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
