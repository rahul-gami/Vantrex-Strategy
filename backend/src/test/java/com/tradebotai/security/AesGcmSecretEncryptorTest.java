package com.tradebotai.security;

import com.tradebotai.config.TradeBotProperties;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AesGcmSecretEncryptorTest {

    private static final String TEST_KEY_BASE64 = Base64.getEncoder()
            .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    private AesGcmSecretEncryptor createEncryptor(String key) {
        TradeBotProperties props = new TradeBotProperties(
                new TradeBotProperties.LiveConfig(false),
                new TradeBotProperties.CryptoConfig(key),
                new TradeBotProperties.CorsConfig(List.of("http://localhost:5173")),
                new TradeBotProperties.AuthConfig("admin", "secret"),
                new TradeBotProperties.BinanceConfig(5000, 10000, 10000, 5000, 1000, 30000, 15000)
        );
        return new AesGcmSecretEncryptor(props);
    }

    @Test
    void encryptDecryptRoundTripAndTamperDetection() {
        AesGcmSecretEncryptor encryptor = createEncryptor(TEST_KEY_BASE64);
        byte[] iv = encryptor.generateIv();
        String secret = "binance-secret-key-xyz-123";
        String aad = "SPOT_TESTNET:conn-1";

        byte[] encrypted = encryptor.encrypt(secret, iv, aad);
        assertThat(new String(encrypted, StandardCharsets.UTF_8)).doesNotContain("binance-secret");
        assertThat(encryptor.decrypt(encrypted, iv, aad)).isEqualTo(secret);

        assertThatThrownBy(() -> encryptor.decrypt(encrypted, iv, "LIVE:conn-1"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void failsFastOnMissingOrInvalidMasterKey() {
        assertThatThrownBy(() -> createEncryptor(""))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> createEncryptor(Base64.getEncoder().encodeToString("short".getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(IllegalStateException.class);
    }
}
