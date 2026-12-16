package com.tradebotai.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SecretMaskingConverterTest {

    @Test
    void masksApiKeySignaturesAndPemKeys() {
        String raw = "X-MBX-APIKEY: myTopSecretApiKey123 query=symbol=BTCUSDT&apiKey=qKey999&signature=abcdef987654 " +
                "{\"secretMaterial\":\"superPrivateMat\"} " +
                "-----BEGIN PRIVATE KEY-----\nMIIEvQIBADANBgkqhkiG9w0BAQ\n-----END PRIVATE KEY-----";
        String masked = SecretMaskingConverter.mask(raw);

        assertThat(masked).doesNotContain("myTopSecretApiKey123");
        assertThat(masked).doesNotContain("qKey999");
        assertThat(masked).doesNotContain("superPrivateMat");
        assertThat(masked).doesNotContain("abcdef987654");
        assertThat(masked).doesNotContain("MIIEvQIBADANBgkqhkiG9w0BAQ");
        assertThat(masked).contains("X-MBX-APIKEY=[REDACTED]");
        assertThat(masked).contains("apiKey=[REDACTED]");
        assertThat(masked).contains("\"secretMaterial\":\"[REDACTED]\"");
        assertThat(masked).contains("signature=[REDACTED]");
        assertThat(masked).contains("[REDACTED_PRIVATE_KEY]");
    }
}
