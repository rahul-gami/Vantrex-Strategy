package com.tradebotai.domain.enums;

public enum TradingEnvironment {
    SPOT_TESTNET(false),
    SPOT_DEMO(false),
    LIVE(true);

    private final boolean liveRealMoney;

    TradingEnvironment(boolean liveRealMoney) {
        this.liveRealMoney = liveRealMoney;
    }

    public boolean isLiveRealMoney() {
        return liveRealMoney;
    }
}
