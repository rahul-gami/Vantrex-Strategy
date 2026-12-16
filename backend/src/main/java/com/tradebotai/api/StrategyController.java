package com.tradebotai.api;

import com.tradebotai.strategy.StrategyConfigService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

/**
 * Section 8: Build Strategy REST endpoints (enforces Bot OFF + all 3 slots EMPTY lock on edits).
 */
@RestController
@RequestMapping("/api/v1/strategy")
public class StrategyController {

    private final StrategyConfigService strategyConfigService;

    public StrategyController(StrategyConfigService strategyConfigService) {
        this.strategyConfigService = strategyConfigService;
    }

    @GetMapping
    public StrategyConfigService.StrategyViewDto getStrategy() {
        return strategyConfigService.getCurrentStrategy();
    }

    @PutMapping
    public StrategyConfigService.StrategyViewDto updateStrategy(
            @Valid @RequestBody UpdateStrategyRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : "USER";
        return strategyConfigService.updateLevel1Amount(request.level1AmountUsdt(), actor);
    }

    public record UpdateStrategyRequest(
            @NotNull @DecimalMin(value = "0.00000001", message = "Level 1 amount X must be positive")
            BigDecimal level1AmountUsdt
    ) {}
}
