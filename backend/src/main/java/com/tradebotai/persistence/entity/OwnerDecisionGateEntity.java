package com.tradebotai.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "owner_decision_gate")
public class OwnerDecisionGateEntity {

    @Id
    @Column(name = "decision_key", length = 64)
    private String decisionKey;

    @Column(nullable = false, length = 32)
    private String category;

    @Column(nullable = false, columnDefinition = "text")
    private String description;

    @Column(name = "gate_status", nullable = false, length = 32)
    private String gateStatus;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "configured_value_json", nullable = false, columnDefinition = "jsonb")
    private String configuredValueJson = "{}";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "demo_default_json", nullable = false, columnDefinition = "jsonb")
    private String demoDefaultJson = "{}";

    @Column(name = "blocks_live", nullable = false)
    private boolean blocksLive = true;

    @Column(name = "confirmed_by", length = 64)
    private String confirmedBy;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public String getDecisionKey() { return decisionKey; }
    public void setDecisionKey(String decisionKey) { this.decisionKey = decisionKey; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getGateStatus() { return gateStatus; }
    public void setGateStatus(String gateStatus) { this.gateStatus = gateStatus; }

    public String getConfiguredValueJson() { return configuredValueJson; }
    public void setConfiguredValueJson(String configuredValueJson) { this.configuredValueJson = configuredValueJson; }

    public String getDemoDefaultJson() { return demoDefaultJson; }
    public void setDemoDefaultJson(String demoDefaultJson) { this.demoDefaultJson = demoDefaultJson; }

    public boolean isBlocksLive() { return blocksLive; }
    public void setBlocksLive(boolean blocksLive) { this.blocksLive = blocksLive; }

    public String getConfirmedBy() { return confirmedBy; }
    public void setConfirmedBy(String confirmedBy) { this.confirmedBy = confirmedBy; }

    public Instant getConfirmedAt() { return confirmedAt; }
    public void setConfirmedAt(Instant confirmedAt) { this.confirmedAt = confirmedAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
