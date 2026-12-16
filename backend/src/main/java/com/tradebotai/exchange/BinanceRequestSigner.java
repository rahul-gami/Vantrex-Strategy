package com.tradebotai.exchange;

import com.tradebotai.domain.enums.AuthMethod;
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.openssl.PEMKeyPair;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.EdECPrivateKey;
import java.security.interfaces.RSAPrivateKey;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Signs Binance Spot API payloads using HMAC-SHA256, Ed25519, or RSA (SHA256withRSA).
 * Never logs or exposes secret/private key material.
 */
@Component
public class BinanceRequestSigner {

    private static final JcaPEMKeyConverter PEM_CONVERTER = new JcaPEMKeyConverter();

    public void validateCredentialMaterial(AuthMethod authMethod, String apiKey, String secretMaterial) {
        if (apiKey == null || apiKey.trim().length() < 8) {
            throw new IllegalArgumentException("API Key format is invalid.");
        }
        if (secretMaterial == null || secretMaterial.isBlank()) {
            throw new IllegalArgumentException("Secret / Private Key material is required.");
        }
        switch (authMethod) {
            case HMAC -> {
                if (secretMaterial.contains("BEGIN ") && secretMaterial.contains("PRIVATE KEY")) {
                    throw new IllegalArgumentException("HMAC authentication requires a Secret Key, not a PEM private key.");
                }
                if (secretMaterial.trim().length() < 8) {
                    throw new IllegalArgumentException("HMAC Secret Key appears too short.");
                }
            }
            case ED25519 -> {
                PrivateKey key = parsePrivateKey(secretMaterial);
                if (!(key instanceof EdECPrivateKey) && !"EdDSA".equalsIgnoreCase(key.getAlgorithm())
                        && !"Ed25519".equalsIgnoreCase(key.getAlgorithm())) {
                    throw new IllegalArgumentException("Provided PEM key is not an Ed25519 private key.");
                }
            }
            case RSA -> {
                PrivateKey key = parsePrivateKey(secretMaterial);
                if (!(key instanceof RSAPrivateKey) && !"RSA".equalsIgnoreCase(key.getAlgorithm())) {
                    throw new IllegalArgumentException("Provided PEM key is not an RSA private key.");
                }
            }
        }
    }

    public String sign(AuthMethod authMethod, String payload, String secretMaterial) {
        try {
            return switch (authMethod) {
                case HMAC -> signHmacSha256(payload, secretMaterial.trim());
                case ED25519 -> signEd25519(payload, parsePrivateKey(secretMaterial));
                case RSA -> signRsaSha256(payload, parsePrivateKey(secretMaterial));
            };
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign Binance request using " + authMethod, ex);
        }
    }

    private String signHmacSha256(String payload, String secretKey) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secretKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] raw = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(raw);
    }

    private String signEd25519(String payload, PrivateKey privateKey) throws Exception {
        Signature signature = Signature.getInstance("Ed25519");
        signature.initSign(privateKey);
        signature.update(payload.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(signature.sign());
    }

    private String signRsaSha256(String payload, PrivateKey privateKey) throws Exception {
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(privateKey);
        signature.update(payload.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(signature.sign());
    }

    private PrivateKey parsePrivateKey(String pemText) {
        String normalized = pemText.trim().replace("\\n", "\n");
        try (PEMParser parser = new PEMParser(new StringReader(normalized))) {
            Object parsed = parser.readObject();
            if (parsed instanceof PrivateKeyInfo info) {
                return PEM_CONVERTER.getPrivateKey(info);
            }
            if (parsed instanceof PEMKeyPair keyPair) {
                return PEM_CONVERTER.getKeyPair(keyPair).getPrivate();
            }
            throw new IllegalArgumentException(
                    "Invalid PEM private key format. Expected PKCS#8 (BEGIN PRIVATE KEY) or PKCS#1 (BEGIN RSA PRIVATE KEY)."
            );
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Unable to parse PEM private key.", ex);
        }
    }

    public static String maskApiKey(String apiKey) {
        String trimmed = apiKey.trim();
        if (trimmed.length() <= 8) {
            return "****";
        }
        return trimmed.substring(0, 4) + "..." + trimmed.substring(trimmed.length() - 4);
    }
}
