package com.tradebotai.exchange;

import com.tradebotai.domain.enums.TradingEnvironment;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

@Component
public class BinanceEnvironmentRegistry {

    private final Map<TradingEnvironment, BinanceEnvironmentProfile> profiles = new EnumMap<>(TradingEnvironment.class);

    public BinanceEnvironmentRegistry() {
        profiles.put(TradingEnvironment.SPOT_TESTNET, new BinanceEnvironmentProfile(
                TradingEnvironment.SPOT_TESTNET,
                "https://testnet.binance.vision",
                "wss://ws-api.testnet.binance.vision/ws-api/v3",
                "wss://stream.testnet.binance.vision",
                Set.of(
                        "testnet.binance.vision",
                        "api1.testnet.binance.vision",
                        "ws-api.testnet.binance.vision",
                        "stream.testnet.binance.vision"
                ),
                false
        ));

        profiles.put(TradingEnvironment.SPOT_DEMO, new BinanceEnvironmentProfile(
                TradingEnvironment.SPOT_DEMO,
                "https://demo-api.binance.com",
                "wss://demo-ws-api.binance.com/ws-api/v3",
                "wss://demo-stream.binance.com",
                Set.of(
                        "demo-api.binance.com",
                        "demo-ws-api.binance.com",
                        "demo-stream.binance.com"
                ),
                false
        ));

        profiles.put(TradingEnvironment.LIVE, new BinanceEnvironmentProfile(
                TradingEnvironment.LIVE,
                "https://api.binance.com",
                "wss://ws-api.binance.com:443/ws-api/v3",
                "wss://stream.binance.com:9443",
                Set.of(
                        "api.binance.com",
                        "api1.binance.com",
                        "api2.binance.com",
                        "api3.binance.com",
                        "ws-api.binance.com",
                        "stream.binance.com"
                ),
                true
        ));
    }

    public BinanceEnvironmentProfile getProfile(TradingEnvironment environment) {
        BinanceEnvironmentProfile profile = profiles.get(environment);
        if (profile == null) {
            throw new IllegalArgumentException("Unsupported trading environment: " + environment);
        }
        return profile;
    }
}
