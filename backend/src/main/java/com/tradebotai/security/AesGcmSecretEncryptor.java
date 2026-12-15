package com.tradebotai.security;

import com.tradebotai.config.TradeBotProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * Backend-only AES-256-GCM envelope encryptor for Binance API credentials at rest.
 * Master key must be supplied outside source control via TRADEBOT_MASTER_KEY.
 */
@Component
public class AesGcmSecretEncryptor {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_LENGTH_BYTES = 12;
    private static final int TAG_LENGTH_BITS = 128;
    private static final int KEY_LENGTH_BYTES = 32;

    private final SecretKey masterKey;
    private final SecureRandom secureRandom = new SecureRandom();

    public AesGcmSecretEncryptor(TradeBotProperties properties) {
        String encodedKey = properties.crypto() != null ? properties.crypto().masterKeyBase64() : null;
        if (encodedKey == null || encodedKey.isBlank()) {
            throw new IllegalStateException(
                    "TRADEBOT_MASTER_KEY is required (32-byte Base64 AES-256 key) and must not be empty."
            );
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(encodedKey.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("TRADEBOT_MASTER_KEY must be valid Base64.", ex);
        }
        if (decoded.length != KEY_LENGTH_BYTES) {
            throw new IllegalStateException(
                    "TRADEBOT_MASTER_KEY must decode to exactly 32 bytes (AES-256), got " + decoded.length
            );
        }
        this.masterKey = new SecretKeySpec(decoded, "AES");
        Arrays.fill(decoded, (byte) 0);
    }

    public byte[] generateIv() {
        byte[] iv = new byte[IV_LENGTH_BYTES];
        secureRandom.nextBytes(iv);
        return iv;
    }

    public byte[] encrypt(String plaintext, byte[] iv, String aadContext) {
        if (plaintext == null || plaintext.isEmpty()) {
            throw new IllegalArgumentException("Plaintext secret cannot be null or empty.");
        }
        validateIv(iv);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, masterKey, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            if (aadContext != null && !aadContext.isEmpty()) {
                cipher.updateAAD(aadContext.getBytes(StandardCharsets.UTF_8));
            }
            return cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to encrypt secret material.", ex);
        }
    }

    public String decrypt(byte[] ciphertext, byte[] iv, String aadContext) {
        if (ciphertext == null || ciphertext.length == 0) {
            throw new IllegalArgumentException("Ciphertext cannot be null or empty.");
        }
        validateIv(iv);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, masterKey, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            if (aadContext != null && !aadContext.isEmpty()) {
                cipher.updateAAD(aadContext.getBytes(StandardCharsets.UTF_8));
            }
            byte[] plain = cipher.doFinal(ciphertext);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to decrypt secret material (tampered or wrong key).", ex);
        }
    }

    private void validateIv(byte[] iv) {
        if (iv == null || iv.length != IV_LENGTH_BYTES) {
            throw new IllegalArgumentException("AES-GCM IV must be exactly 12 bytes.");
        }
    }
}
