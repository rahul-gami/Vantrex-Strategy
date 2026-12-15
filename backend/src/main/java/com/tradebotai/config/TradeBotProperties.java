package com.tradebotai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "tradebot")
public record TradeBotProperties(
        LiveConfig live,
        CryptoConfig crypto,
        CorsConfig cors,
        AuthConfig auth,
        BinanceConfig binance
) {
    public record LiveConfig(boolean enabled) {
    }

    public record CryptoConfig(String masterKeyBase64) {
    }

    public record CorsConfig(List<String> allowedOrigins) {
    }

    public record AuthConfig(String bootstrapUsername, String bootstrapPassword) {
    }

    public record BinanceConfig(
            long connectTimeoutMs,
            long readTimeoutMs,
            long writeTimeoutMs,
            long recvWindowMs,
            long wsReconnectBaseMs,
            long wsReconnectMaxMs,
            long staleMarketThresholdMs
    ) {
    }
}
