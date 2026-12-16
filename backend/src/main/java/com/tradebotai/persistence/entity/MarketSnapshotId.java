package com.tradebotai.persistence.entity;

import java.io.Serializable;
import java.util.Objects;

public class MarketSnapshotId implements Serializable {

    private String environment;
    private String symbol;

    public MarketSnapshotId() {}

    public MarketSnapshotId(String environment, String symbol) {
        this.environment = environment;
        this.symbol = symbol;
    }

    public String getEnvironment() {
        return environment;
    }

    public void setEnvironment(String environment) {
        this.environment = environment;
    }

    public String getSymbol() {
        return symbol;
    }

    public void setSymbol(String symbol) {
        this.symbol = symbol;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof MarketSnapshotId that)) return false;
        return Objects.equals(environment, that.environment) && Objects.equals(symbol, that.symbol);
    }

    @Override
    public int hashCode() {
        return Objects.hash(environment, symbol);
    }
}
