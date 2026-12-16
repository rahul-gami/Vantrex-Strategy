package com.tradebotai.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "eligibility_decision")
public class EligibilityDecisionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 24)
    private String environment;

    @Column(nullable = false, length = 32)
    private String symbol;

    @Column(nullable = false)
    private boolean eligible;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "filter_results_json", nullable = false, columnDefinition = "jsonb")
    private String filterResultsJson = "{}";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "exclusion_reasons_json", nullable = false, columnDefinition = "jsonb")
    private String exclusionReasonsJson = "[]";

    @Column(name = "config_version", nullable = false)
    private int configVersion;

    @Column(name = "evaluated_at", nullable = false)
    private Instant evaluatedAt = Instant.now();

    public Long getId() { return id; }
    public String getEnvironment() { return environment; }
    public void setEnvironment(String environment) { this.environment = environment; }
    public String getSymbol() { return symbol; }
    public void setSymbol(String symbol) { this.symbol = symbol; }
    public boolean isEligible() { return eligible; }
    public void setEligible(boolean eligible) { this.eligible = eligible; }
    public String getFilterResultsJson() { return filterResultsJson; }
    public void setFilterResultsJson(String filterResultsJson) { this.filterResultsJson = filterResultsJson; }
    public String getExclusionReasonsJson() { return exclusionReasonsJson; }
    public void setExclusionReasonsJson(String exclusionReasonsJson) { this.exclusionReasonsJson = exclusionReasonsJson; }
    public int getConfigVersion() { return configVersion; }
    public void setConfigVersion(int configVersion) { this.configVersion = configVersion; }
    public Instant getEvaluatedAt() { return evaluatedAt; }
    public void setEvaluatedAt(Instant evaluatedAt) { this.evaluatedAt = evaluatedAt; }
}
