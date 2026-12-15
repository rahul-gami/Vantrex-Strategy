package com.tradebotai.persistence.entity;

import com.tradebotai.domain.enums.OperationalState;
import com.tradebotai.domain.enums.TradingEnvironment;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "bot_runtime_state")
public class BotRuntimeStateEntity {

    @Id
    @Column(columnDefinition = "smallint")
    private Short id = 1;

    @Column(name = "bot_enabled", nullable = false)
    private boolean botEnabled;

    @Enumerated(EnumType.STRING)
    @Column(name = "active_environment", nullable = false, length = 24)
    private TradingEnvironment activeEnvironment = TradingEnvironment.SPOT_TESTNET;

    @Enumerated(EnumType.STRING)
    @Column(name = "global_operational_state", nullable = false, length = 32)
    private OperationalState globalOperationalState = OperationalState.PAUSED;

    @Column(name = "live_confirmed_at")
    private Instant liveConfirmedAt;

    @Column(name = "live_confirmed_by", length = 64)
    private String liveConfirmedBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @Version
    @Column(nullable = false)
    private Long version = 0L;

    public Short getId() { return id; }
    public void setId(Short id) { this.id = id; }

    public boolean isBotEnabled() { return botEnabled; }
    public void setBotEnabled(boolean botEnabled) { this.botEnabled = botEnabled; }

    public TradingEnvironment getActiveEnvironment() { return activeEnvironment; }
    public void setActiveEnvironment(TradingEnvironment activeEnvironment) { this.activeEnvironment = activeEnvironment; }

    public OperationalState getGlobalOperationalState() { return globalOperationalState; }
    public void setGlobalOperationalState(OperationalState globalOperationalState) {
        this.globalOperationalState = globalOperationalState;
    }

    public Instant getLiveConfirmedAt() { return liveConfirmedAt; }
    public void setLiveConfirmedAt(Instant liveConfirmedAt) { this.liveConfirmedAt = liveConfirmedAt; }

    public String getLiveConfirmedBy() { return liveConfirmedBy; }
    public void setLiveConfirmedBy(String liveConfirmedBy) { this.liveConfirmedBy = liveConfirmedBy; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }

    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
