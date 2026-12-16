package com.tradebotai.persistence.entity;

import com.tradebotai.domain.enums.AuthMethod;
import com.tradebotai.domain.enums.TradingEnvironment;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "api_connection")
public class ApiConnectionEntity {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, unique = true, length = 24)
    private TradingEnvironment environment;

    @Enumerated(EnumType.STRING)
    @Column(name = "auth_method", nullable = false, length = 16)
    private AuthMethod authMethod;

    @Column(name = "api_key_masked", nullable = false, length = 64)
    private String apiKeyMasked;

    @Column(name = "encrypted_api_key", nullable = false)
    private byte[] encryptedApiKey;

    @Column(name = "encrypted_secret_material", nullable = false)
    private byte[] encryptedSecretMaterial;

    @Column(name = "encryption_iv", nullable = false)
    private byte[] encryptionIv;

    @Column(name = "key_version", nullable = false)
    private int keyVersion = 1;

    @Column(nullable = false, length = 32)
    private String status = "DISCONNECTED";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "permissions_json", nullable = false, columnDefinition = "jsonb")
    private String permissionsJson = "[]";

    @Column(name = "can_read_account", nullable = false)
    private boolean canReadAccount;

    @Column(name = "can_trade", nullable = false)
    private boolean canTrade;

    @Column(name = "withdrawals_disabled_safe", nullable = false)
    private boolean withdrawalsDisabledSafe = true;

    @Column(name = "last_health_check_at")
    private Instant lastHealthCheckAt;

    @Column(name = "last_account_sync_at")
    private Instant lastAccountSyncAt;

    @Column(name = "last_error_code", length = 64)
    private String lastErrorCode;

    @Column(name = "last_error_message", columnDefinition = "text")
    private String lastErrorMessage;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @Version
    @Column(nullable = false)
    private Long version = 0L;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public TradingEnvironment getEnvironment() { return environment; }
    public void setEnvironment(TradingEnvironment environment) { this.environment = environment; }
    public AuthMethod getAuthMethod() { return authMethod; }
    public void setAuthMethod(AuthMethod authMethod) { this.authMethod = authMethod; }
    public String getApiKeyMasked() { return apiKeyMasked; }
    public void setApiKeyMasked(String apiKeyMasked) { this.apiKeyMasked = apiKeyMasked; }
    public byte[] getEncryptedApiKey() { return encryptedApiKey; }
    public void setEncryptedApiKey(byte[] encryptedApiKey) { this.encryptedApiKey = encryptedApiKey; }
    public byte[] getEncryptedSecretMaterial() { return encryptedSecretMaterial; }
    public void setEncryptedSecretMaterial(byte[] encryptedSecretMaterial) { this.encryptedSecretMaterial = encryptedSecretMaterial; }
    public byte[] getEncryptionIv() { return encryptionIv; }
    public void setEncryptionIv(byte[] encryptionIv) { this.encryptionIv = encryptionIv; }
    public int getKeyVersion() { return keyVersion; }
    public void setKeyVersion(int keyVersion) { this.keyVersion = keyVersion; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getPermissionsJson() { return permissionsJson; }
    public void setPermissionsJson(String permissionsJson) { this.permissionsJson = permissionsJson; }
    public boolean isCanReadAccount() { return canReadAccount; }
    public void setCanReadAccount(boolean canReadAccount) { this.canReadAccount = canReadAccount; }
    public boolean isCanTrade() { return canTrade; }
    public void setCanTrade(boolean canTrade) { this.canTrade = canTrade; }
    public boolean isWithdrawalsDisabledSafe() { return withdrawalsDisabledSafe; }
    public void setWithdrawalsDisabledSafe(boolean withdrawalsDisabledSafe) { this.withdrawalsDisabledSafe = withdrawalsDisabledSafe; }
    public Instant getLastHealthCheckAt() { return lastHealthCheckAt; }
    public void setLastHealthCheckAt(Instant lastHealthCheckAt) { this.lastHealthCheckAt = lastHealthCheckAt; }
    public Instant getLastAccountSyncAt() { return lastAccountSyncAt; }
    public void setLastAccountSyncAt(Instant lastAccountSyncAt) { this.lastAccountSyncAt = lastAccountSyncAt; }
    public String getLastErrorCode() { return lastErrorCode; }
    public void setLastErrorCode(String lastErrorCode) { this.lastErrorCode = lastErrorCode; }
    public String getLastErrorMessage() { return lastErrorMessage; }
    public void setLastErrorMessage(String lastErrorMessage) { this.lastErrorMessage = lastErrorMessage; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
