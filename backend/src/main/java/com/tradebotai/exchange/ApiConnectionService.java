package com.tradebotai.exchange;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradebotai.accounting.AccountBalanceService;
import com.tradebotai.config.SecretMaskingConverter;
import com.tradebotai.domain.enums.AuthMethod;
import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.monitoring.AuditEventService;
import com.tradebotai.persistence.entity.ApiConnectionEntity;
import com.tradebotai.persistence.entity.SystemHealthEntity;
import com.tradebotai.persistence.repo.ApiConnectionRepository;
import com.tradebotai.persistence.repo.SystemHealthRepository;
import com.tradebotai.security.AesGcmSecretEncryptor;
import com.tradebotai.slot.UpdateLockService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ApiConnectionService {

    private final ApiConnectionRepository connectionRepository;
    private final SystemHealthRepository systemHealthRepository;
    private final AesGcmSecretEncryptor encryptor;
    private final BinanceRequestSigner signer;
    private final BinanceRestClient restClient;
    private final AccountBalanceService balanceService;
    private final UpdateLockService updateLockService;
    private final AuditEventService auditEventService;
    private final ObjectMapper objectMapper;

    public ApiConnectionService(
            ApiConnectionRepository connectionRepository,
            SystemHealthRepository systemHealthRepository,
            AesGcmSecretEncryptor encryptor,
            BinanceRequestSigner signer,
            BinanceRestClient restClient,
            AccountBalanceService balanceService,
            UpdateLockService updateLockService,
            AuditEventService auditEventService,
            ObjectMapper objectMapper
    ) {
        this.connectionRepository = connectionRepository;
        this.systemHealthRepository = systemHealthRepository;
        this.encryptor = encryptor;
        this.signer = signer;
        this.restClient = restClient;
        this.balanceService = balanceService;
        this.updateLockService = updateLockService;
        this.auditEventService = auditEventService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public List<ConnectionStatusDto> listConnections() {
        UpdateLockService.LockEvaluation lock = updateLockService.evaluateLock("update API credentials");
        return java.util.Arrays.stream(TradingEnvironment.values())
                .map(env -> connectionRepository.findByEnvironment(env)
                        .map(c -> toDto(c, lock))
                        .orElse(new ConnectionStatusDto(
                                env.name(),
                                null,
                                null,
                                "DISCONNECTED",
                                List.of(),
                                false,
                                false,
                                true,
                                null,
                                null,
                                null,
                                null,
                                lock.unlocked(),
                                lock.blockingReason()
                        )))
                .toList();
    }

    @Transactional
    public ConnectionStatusDto saveAndConnect(
            TradingEnvironment environment,
            AuthMethod authMethod,
            String apiKey,
            String secretMaterial,
            String overrideBaseUrl
    ) {
        updateLockService.assertUnlocked("update API credentials");
        signer.validateCredentialMaterial(authMethod, apiKey, secretMaterial);

        ApiConnectionEntity entity = connectionRepository.findByEnvironment(environment)
                .orElseGet(() -> {
                    ApiConnectionEntity e = new ApiConnectionEntity();
                    e.setId(UUID.randomUUID());
                    e.setEnvironment(environment);
                    e.setCreatedAt(Instant.now());
                    return e;
                });

        byte[] iv = encryptor.generateIv();
        String aad = environment.name() + ":" + entity.getId();
        entity.setAuthMethod(authMethod);
        entity.setApiKeyMasked(BinanceRequestSigner.maskApiKey(apiKey));
        entity.setEncryptedApiKey(encryptor.encrypt(apiKey.trim(), iv, aad));
        entity.setEncryptedSecretMaterial(encryptor.encrypt(secretMaterial.trim(), iv, aad));
        entity.setEncryptionIv(iv);
        entity.setStatus("CONNECTING");
        entity.setUpdatedAt(Instant.now());
        connectionRepository.save(entity);

        auditEventService.record(
                "API_CREDENTIALS_UPDATED",
                environment.name(),
                null,
                null,
                null,
                UUID.randomUUID(),
                "USER",
                null,
                "CONNECTING",
                "Encrypted credentials updated for " + environment + " using " + authMethod,
                "{}"
        );

        return verifyAndSyncInternal(entity, apiKey.trim(), secretMaterial.trim(), overrideBaseUrl);
    }

    @Transactional
    public ConnectionStatusDto connectOrSyncExisting(TradingEnvironment environment, String overrideBaseUrl) {
        ApiConnectionEntity entity = connectionRepository.findByEnvironment(environment)
                .orElseThrow(() -> new IllegalStateException("No saved API credentials for " + environment));
        DecryptedCredentials creds = decryptCredentials(entity);
        return verifyAndSyncInternal(entity, creds.apiKey(), creds.secretMaterial(), overrideBaseUrl);
    }

    public ConnectionVerificationResult testCredentialsWithoutSaving(
            TradingEnvironment environment,
            AuthMethod authMethod,
            String apiKey,
            String secretMaterial,
            String overrideBaseUrl
    ) {
        signer.validateCredentialMaterial(authMethod, apiKey, secretMaterial);
        try {
            restClient.syncServerTime(environment, overrideBaseUrl);
            List<BinanceDtos.ExchangeSymbolInfo> exchangeInfo = restClient.getExchangeInfo(environment, overrideBaseUrl);
            BinanceDtos.AccountInfo account = restClient.getAccountInfo(
                    environment, overrideBaseUrl, authMethod, apiKey.trim(), secretMaterial.trim()
            );
            boolean canOrderTest = checkSpotOrderPermission(
                    environment, overrideBaseUrl, authMethod, apiKey.trim(), secretMaterial.trim(), exchangeInfo
            );
            return new ConnectionVerificationResult(
                    account.canTrade() && canOrderTest,
                    account.canTrade(),
                    canOrderTest,
                    !environment.isLiveRealMoney() || !account.canWithdraw(),
                    account.permissions(),
                    "Successfully verified " + environment + " connectivity, signature, and Spot permissions."
            );
        } catch (BinanceApiException ex) {
            return new ConnectionVerificationResult(
                    false,
                    false,
                    false,
                    true,
                    List.of(),
                    "Connection check failed (" + ex.getCategory() + "): " + SecretMaskingConverter.mask(ex.getMessage())
            );
        }
    }

    @Transactional
    public ConnectionStatusDto disconnect(TradingEnvironment environment) {
        ApiConnectionEntity entity = connectionRepository.findByEnvironment(environment)
                .orElseThrow(() -> new IllegalStateException("No connection configured for " + environment));
        String prev = entity.getStatus();
        entity.setStatus("DISCONNECTED");
        entity.setUpdatedAt(Instant.now());
        connectionRepository.save(entity);

        auditEventService.record(
                "API_DISCONNECTED",
                environment.name(),
                null,
                null,
                null,
                UUID.randomUUID(),
                "USER",
                prev,
                "DISCONNECTED",
                "Disconnected " + environment + " Binance connection",
                "{}"
        );
        return toDto(entity, updateLockService.evaluateLock("update API credentials"));
    }

    public DecryptedCredentials decryptCredentials(ApiConnectionEntity entity) {
        String aad = entity.getEnvironment().name() + ":" + entity.getId();
        String apiKey = encryptor.decrypt(entity.getEncryptedApiKey(), entity.getEncryptionIv(), aad);
        String secret = encryptor.decrypt(entity.getEncryptedSecretMaterial(), entity.getEncryptionIv(), aad);
        return new DecryptedCredentials(apiKey, secret);
    }

    private ConnectionStatusDto verifyAndSyncInternal(
            ApiConnectionEntity entity,
            String apiKey,
            String secretMaterial,
            String overrideBaseUrl
    ) {
        Instant now = Instant.now();
        long startNanos = System.nanoTime();
        TradingEnvironment env = entity.getEnvironment();
        try {
            restClient.syncServerTime(env, overrideBaseUrl);
            List<BinanceDtos.ExchangeSymbolInfo> exchangeInfo = restClient.getExchangeInfo(env, overrideBaseUrl);
            updateComponentHealth("BINANCE_PUBLIC_REST", "UP", (System.nanoTime() - startNanos) / 1_000_000L, null, null);

            long privStart = System.nanoTime();
            BinanceDtos.AccountInfo account = restClient.getAccountInfo(
                    env, overrideBaseUrl, entity.getAuthMethod(), apiKey, secretMaterial
            );
            boolean canPlaceOrders = checkSpotOrderPermission(
                    env, overrideBaseUrl, entity.getAuthMethod(), apiKey, secretMaterial, exchangeInfo
            );
            long privLatency = (System.nanoTime() - privStart) / 1_000_000L;

            entity.setCanReadAccount(true);
            entity.setCanTrade(account.canTrade() && canPlaceOrders);
            entity.setWithdrawalsDisabledSafe(!env.isLiveRealMoney() || !account.canWithdraw());
            entity.setPermissionsJson(toJson(account.permissions()));
            entity.setLastHealthCheckAt(now);
            entity.setUpdatedAt(now);

            if (!entity.isCanTrade()) {
                entity.setStatus("PERMISSION_ERROR");
                entity.setLastErrorCode("SPOT_TRADE_PERMISSION_MISSING");
                entity.setLastErrorMessage("API key can read account, but Spot trading permission is disabled or test order failed.");
                updateComponentHealth("BINANCE_PRIVATE_REST", "DEGRADED", privLatency,
                        "SPOT_TRADE_PERMISSION_MISSING", entity.getLastErrorMessage());
            } else {
                entity.setStatus("CONNECTED");
                entity.setLastAccountSyncAt(now);
                entity.setLastErrorCode(null);
                entity.setLastErrorMessage(null);
                balanceService.recordSnapshot(env, account);
                updateComponentHealth("BINANCE_PRIVATE_REST", "UP", privLatency, null, null);
            }
            connectionRepository.save(entity);
        } catch (BinanceApiException ex) {
            entity.setLastHealthCheckAt(now);
            entity.setUpdatedAt(now);
            entity.setLastErrorCode(ex.getCategory().name());
            entity.setLastErrorMessage(SecretMaskingConverter.mask(ex.getMessage()));
            entity.setStatus(switch (ex.getCategory()) {
                case PERMANENT_AUTH -> "AUTH_ERROR";
                case PERMISSION_DENIED -> "PERMISSION_ERROR";
                default -> "DEGRADED";
            });
            connectionRepository.save(entity);
            updateComponentHealth("BINANCE_PRIVATE_REST", "DOWN", null, ex.getCategory().name(), entity.getLastErrorMessage());
        }

        return toDto(entity, updateLockService.evaluateLock("update API credentials"));
    }

    private boolean checkSpotOrderPermission(
            TradingEnvironment env,
            String overrideBaseUrl,
            AuthMethod authMethod,
            String apiKey,
            String secretMaterial,
            List<BinanceDtos.ExchangeSymbolInfo> exchangeInfo
    ) {
        String probeSymbol = exchangeInfo.stream()
                .filter(s -> "TRADING".equals(s.status()) && "USDT".equals(s.quoteAsset()) && s.spotTradingAllowed())
                .map(BinanceDtos.ExchangeSymbolInfo::symbol)
                .filter("BTCUSDT"::equals)
                .findFirst()
                .orElseGet(() -> exchangeInfo.stream()
                        .filter(s -> "TRADING".equals(s.status()) && "USDT".equals(s.quoteAsset()) && s.spotTradingAllowed())
                        .map(BinanceDtos.ExchangeSymbolInfo::symbol)
                        .findFirst()
                        .orElse("BTCUSDT"));
        try {
            restClient.testSpotOrderPermission(
                    env, overrideBaseUrl, authMethod, apiKey, secretMaterial, probeSymbol, new BigDecimal("20")
            );
            return true;
        } catch (BinanceApiException ex) {
            if (ex.getCategory() == BinanceApiException.ErrorCategory.PERMISSION_DENIED
                    || ex.getCategory() == BinanceApiException.ErrorCategory.PERMANENT_AUTH) {
                return false;
            }
            // If filter/notional rejected on a symbol, signature & trading endpoint were still reached
            return ex.getCategory() == BinanceApiException.ErrorCategory.EXCHANGE_REJECTED;
        }
    }

    private void updateComponentHealth(String component, String status, Long latencyMs, String errCode, String errMsg) {
        Instant now = Instant.now();
        SystemHealthEntity health = systemHealthRepository.findById(component).orElseGet(() -> {
            SystemHealthEntity e = new SystemHealthEntity();
            e.setComponent(component);
            return e;
        });
        health.setStatus(status);
        health.setLatencyMs(latencyMs);
        if ("UP".equals(status)) {
            health.setLastSuccessAt(now);
        }
        health.setErrorCode(errCode);
        health.setErrorMessage(errMsg);
        health.setObservedAt(now);
        systemHealthRepository.save(health);
    }

    private ConnectionStatusDto toDto(ApiConnectionEntity entity, UpdateLockService.LockEvaluation lock) {
        List<String> perms;
        try {
            perms = objectMapper.readValue(
                    entity.getPermissionsJson(),
                    objectMapper.getTypeFactory().constructCollectionType(List.class, String.class)
            );
        } catch (Exception ex) {
            perms = List.of();
        }
        return new ConnectionStatusDto(
                entity.getEnvironment().name(),
                entity.getAuthMethod().name(),
                entity.getApiKeyMasked(),
                entity.getStatus(),
                perms,
                entity.isCanReadAccount(),
                entity.isCanTrade(),
                entity.isWithdrawalsDisabledSafe(),
                entity.getLastHealthCheckAt(),
                entity.getLastAccountSyncAt(),
                entity.getLastErrorCode(),
                entity.getLastErrorMessage(),
                lock.unlocked(),
                lock.blockingReason()
        );
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            return "[]";
        }
    }

    public record DecryptedCredentials(String apiKey, String secretMaterial) {}

    public record ConnectionStatusDto(
            String environment,
            String authMethod,
            String apiKeyMasked,
            String status,
            List<String> permissions,
            boolean canReadAccount,
            boolean canTrade,
            boolean withdrawalsDisabledSafe,
            Instant lastHealthCheckAt,
            Instant lastAccountSyncAt,
            String lastErrorCode,
            String lastErrorMessage,
            boolean credentialUpdateAllowed,
            String credentialUpdateBlockedReason
    ) {}

    public record ConnectionVerificationResult(
            boolean passed,
            boolean canReadAccount,
            boolean canTrade,
            boolean withdrawalsDisabledSafe,
            List<String> permissions,
            String message
    ) {}
}
