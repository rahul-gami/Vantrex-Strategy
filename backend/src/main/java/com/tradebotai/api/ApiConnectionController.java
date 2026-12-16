package com.tradebotai.api;

import com.tradebotai.accounting.AccountBalanceService;
import com.tradebotai.config.TradeBotProperties;
import com.tradebotai.domain.enums.AuthMethod;
import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.exchange.ApiConnectionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST API for Binance Spot connection management, credential updates (subject to Section 3.3 lock),
 * permission verification, and synced USDT balance overview.
 */
@RestController
@RequestMapping("/api/v1/connections")
public class ApiConnectionController {

    private final ApiConnectionService apiConnectionService;
    private final AccountBalanceService accountBalanceService;
    private final TradeBotProperties properties;

    public ApiConnectionController(
            ApiConnectionService apiConnectionService,
            AccountBalanceService accountBalanceService,
            TradeBotProperties properties
    ) {
        this.apiConnectionService = apiConnectionService;
        this.accountBalanceService = accountBalanceService;
        this.properties = properties;
    }

    @GetMapping
    public ConnectionsOverviewResponse listConnections() {
        boolean liveEnabled = properties.live() != null && properties.live().enabled();
        return new ConnectionsOverviewResponse(liveEnabled, apiConnectionService.listConnections());
    }

    @PostMapping("/{environment}")
    public ApiConnectionService.ConnectionStatusDto saveAndConnect(
            @PathVariable TradingEnvironment environment,
            @Valid @RequestBody SaveConnectionRequest request
    ) {
        assertEnvironmentAllowed(environment);
        return apiConnectionService.saveAndConnect(
                environment,
                request.authMethod(),
                request.apiKey(),
                request.secretMaterial(),
                null
        );
    }

    @PostMapping("/{environment}/test")
    public ApiConnectionService.ConnectionVerificationResult testCredentials(
            @PathVariable TradingEnvironment environment,
            @Valid @RequestBody SaveConnectionRequest request
    ) {
        assertEnvironmentAllowed(environment);
        return apiConnectionService.testCredentialsWithoutSaving(
                environment,
                request.authMethod(),
                request.apiKey(),
                request.secretMaterial(),
                null
        );
    }

    @PostMapping("/{environment}/sync")
    public ApiConnectionService.ConnectionStatusDto syncConnection(
            @PathVariable TradingEnvironment environment
    ) {
        assertEnvironmentAllowed(environment);
        return apiConnectionService.connectOrSyncExisting(environment, null);
    }

    @PostMapping("/{environment}/disconnect")
    public ApiConnectionService.ConnectionStatusDto disconnect(
            @PathVariable TradingEnvironment environment
    ) {
        return apiConnectionService.disconnect(environment);
    }

    @GetMapping("/{environment}/balance")
    public AccountBalanceService.BalanceOverviewDto balanceOverview(
            @PathVariable TradingEnvironment environment
    ) {
        return accountBalanceService.getLatestOverview(environment);
    }

    private void assertEnvironmentAllowed(TradingEnvironment environment) {
        if (environment.isLiveRealMoney() && (properties.live() == null || !properties.live().enabled())) {
            throw new IllegalStateException(
                    "Live environment is disabled until Phase 9 owner approval and explicit Live enablement."
            );
        }
    }

    public record ConnectionsOverviewResponse(
            boolean liveEnabled,
            List<ApiConnectionService.ConnectionStatusDto> connections
    ) {}

    public record SaveConnectionRequest(
            @NotNull AuthMethod authMethod,
            @NotBlank String apiKey,
            @NotBlank String secretMaterial
    ) {}
}
