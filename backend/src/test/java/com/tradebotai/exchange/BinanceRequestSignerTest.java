package com.tradebotai.exchange;

import com.tradebotai.domain.enums.AuthMethod;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BinanceRequestSignerTest {

    private final BinanceRequestSigner signer = new BinanceRequestSigner();

    @Test
    void signsHmacSha256Deterministically() {
        String payload = "symbol=LTCBTC&side=BUY&type=LIMIT&timeInForce=GTC&quantity=1&price=0.1&recvWindow=5000&timestamp=1499827319559";
        String secret = "NhqPtmdSJYdKjVHjA7PZj4Mge3R5YNiP1e3UZjInClVN65XAbvqqM6A7H5fATj0j";

        signer.validateCredentialMaterial(AuthMethod.HMAC, "vmPUZE6mv9SD5VNHk4HlWFsOr6aKE2zvsw0MuIgwCIPy6utIco14y7Ju91duEh8A", secret);
        String sig = signer.sign(AuthMethod.HMAC, payload, secret);

        assertThat(sig).isEqualTo("c8db56825ae71d6d79447849e617115f4a920fa2acdcab2b053c4b2838bd6b71");
    }

    @Test
    void signsAndVerifiesEd25519Pkcs8Pem() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("Ed25519");
        KeyPair kp = kpg.generateKeyPair();
        String pem = toPkcs8Pem(kp.getPrivate().getEncoded());

        signer.validateCredentialMaterial(AuthMethod.ED25519, "test_api_key_1234", pem);
        String payload = "timestamp=1700000000000&recvWindow=5000";
        String sigB64 = signer.sign(AuthMethod.ED25519, payload, pem);

        Signature verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(kp.getPublic());
        verifier.update(payload.getBytes(StandardCharsets.UTF_8));
        assertThat(verifier.verify(Base64.getDecoder().decode(sigB64))).isTrue();
    }

    @Test
    void signsAndVerifiesRsaPkcs8Pem() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();
        String pem = toPkcs8Pem(kp.getPrivate().getEncoded());

        signer.validateCredentialMaterial(AuthMethod.RSA, "test_rsa_key_1234", pem);
        String payload = "timestamp=1700000000000&recvWindow=5000";
        String sigB64 = signer.sign(AuthMethod.RSA, payload, pem);

        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(kp.getPublic());
        verifier.update(payload.getBytes(StandardCharsets.UTF_8));
        assertThat(verifier.verify(Base64.getDecoder().decode(sigB64))).isTrue();
    }

    @Test
    void rejectsMismatchedOrMalformedCredentials() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        String rsaPem = toPkcs8Pem(kpg.generateKeyPair().getPrivate().getEncoded());

        assertThatThrownBy(() -> signer.validateCredentialMaterial(AuthMethod.HMAC, "short", "secret1234"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> signer.validateCredentialMaterial(AuthMethod.HMAC, "valid_api_key_123", rsaPem))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> signer.validateCredentialMaterial(AuthMethod.ED25519, "valid_api_key_123", rsaPem))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(BinanceRequestSigner.maskApiKey("vmPUZE6mv9SD5VNHk4HlWFsOr6aKE2zv")).isEqualTo("vmPU...E2zv");
    }

    private static String toPkcs8Pem(byte[] encoded) {
        String b64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8)).encodeToString(encoded);
        return "-----BEGIN PRIVATE KEY-----\n" + b64 + "\n-----END PRIVATE KEY-----";
    }
}
