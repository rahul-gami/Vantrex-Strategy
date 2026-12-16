package com.tradebotai.api;

import com.tradebotai.config.TradeBotProperties;
import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.scanner.MarketScannerService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for Market Priority List, 6-filter eligibility breakdown, and Dynamic Top 3.
 * Continues operating even while Bot is OFF (Section 4.6).
 */
@RestController
@RequestMapping("/api/v1/market")
public class MarketScannerController {

    private final MarketScannerService marketScannerService;
    private final TradeBotProperties properties;

    public MarketScannerController(MarketScannerService marketScannerService, TradeBotProperties properties) {
        this.marketScannerService = marketScannerService;
        this.properties = properties;
    }

    @GetMapping("/{environment}")
    public MarketScannerService.MarketViewResponse getMarketView(@PathVariable TradingEnvironment environment) {
        return marketScannerService.getMarketView(environment);
    }

    @PostMapping("/{environment}/scan")
    public MarketScannerService.ScanSummary triggerScan(@PathVariable TradingEnvironment environment) {
        if (environment.isLiveRealMoney() && (properties.live() == null || !properties.live().enabled())) {
            throw new IllegalStateException("Live market scan is disabled until Phase 9 owner approval.");
        }
        return marketScannerService.runScan(environment, null);
    }
}
