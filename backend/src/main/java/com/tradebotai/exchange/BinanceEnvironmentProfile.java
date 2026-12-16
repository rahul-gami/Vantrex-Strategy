package com.tradebotai.exchange;

import com.tradebotai.domain.enums.TradingEnvironment;

import java.net.URI;
import java.util.Set;

/**
 * Immutable endpoint and host-allowlist profile for a Binance Spot environment.
 */
public record BinanceEnvironmentProfile(
        TradingEnvironment environment,
        String restBaseUrl,
        String wsApiUrl,
        String marketStreamBaseUrl,
        Set<String> allowedHosts,
        boolean supportsSapiRestrictions
) {
    public void assertAllowedUrl(String url) {
        URI uri = URI.create(url);
        String host = uri.getHost();
        if (host == null || !allowedHosts.contains(host)) {
            throw new SecurityException(
                    "Blocked outbound Binance request to host '" + host + "' for environment " + environment
            );
        }
        String path = uri.getPath() != null ? uri.getPath() : "";
        if (path.contains("/fapi/") || path.contains("/dapi/") || path.contains("/capital/withdraw")) {
            throw new SecurityException("Blocked forbidden futures/withdrawal endpoint: " + path);
        }
    }
}
