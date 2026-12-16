package com.tradebotai.scanner;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradebotai.config.TradeBotProperties;
import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.exchange.BinanceDtos;
import com.tradebotai.exchange.BinanceRestClient;
import com.tradebotai.persistence.entity.EligibilityDecisionEntity;
import com.tradebotai.persistence.entity.MarketSnapshotEntity;
import com.tradebotai.persistence.entity.OwnerDecisionGateEntity;
import com.tradebotai.persistence.entity.StrategyConfigEntity;
import com.tradebotai.persistence.entity.SystemHealthEntity;
import com.tradebotai.persistence.entity.TradeEntity;
import com.tradebotai.persistence.repo.EligibilityDecisionRepository;
import com.tradebotai.persistence.repo.MarketSnapshotRepository;
import com.tradebotai.persistence.repo.OwnerDecisionGateRepository;
import com.tradebotai.persistence.repo.StrategyConfigRepository;
import com.tradebotai.persistence.repo.SystemHealthRepository;
import com.tradebotai.persistence.repo.TradeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Sections 4 & 5: Market Scanner, 6 Mandatory Filters, 24h Decline Ranking, and Dynamic Top 3.
 * Continues updating even while Bot is OFF.
 */
@Service
public class MarketScannerService {

    private static final Logger log = LoggerFactory.getLogger(MarketScannerService.class);
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final int MAX_DEPTH_PROBES_PER_SCAN = 30;

    private final BinanceRestClient restClient;
    private final ExchangeFilterValidator exchangeFilterValidator;
    private final MarketDataValidator marketDataValidator;
    private final MarketSnapshotRepository snapshotRepository;
    private final EligibilityDecisionRepository eligibilityDecisionRepository;
    private final StrategyConfigRepository strategyConfigRepository;
    private final OwnerDecisionGateRepository decisionGateRepository;
    private final TradeRepository tradeRepository;
    private final SystemHealthRepository systemHealthRepository;
    private final TradeBotProperties properties;
    private final ObjectMapper objectMapper;

    public MarketScannerService(
            BinanceRestClient restClient,
            ExchangeFilterValidator exchangeFilterValidator,
            MarketDataValidator marketDataValidator,
            MarketSnapshotRepository snapshotRepository,
            EligibilityDecisionRepository eligibilityDecisionRepository,
            StrategyConfigRepository strategyConfigRepository,
            OwnerDecisionGateRepository decisionGateRepository,
            TradeRepository tradeRepository,
            SystemHealthRepository systemHealthRepository,
            TradeBotProperties properties,
            ObjectMapper objectMapper
    ) {
        this.restClient = restClient;
        this.exchangeFilterValidator = exchangeFilterValidator;
        this.marketDataValidator = marketDataValidator;
        this.snapshotRepository = snapshotRepository;
        this.eligibilityDecisionRepository = eligibilityDecisionRepository;
        this.strategyConfigRepository = strategyConfigRepository;
        this.decisionGateRepository = decisionGateRepository;
        this.tradeRepository = tradeRepository;
        this.systemHealthRepository = systemHealthRepository;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public ScanSummary runScan(TradingEnvironment environment, String overrideBaseUrl) {
        Instant now = Instant.now();
        long startNanos = System.nanoTime();

        StrategyConfigEntity strategy = strategyConfigRepository.findFirstByIsActiveTrue()
                .orElseThrow(() -> new IllegalStateException("No active strategy_config found."));

        ScannerThresholds thresholds = loadThresholds();
        long staleMs = properties.binance() != null ? properties.binance().staleMarketThresholdMs() : 15000L;

        List<BinanceDtos.ExchangeSymbolInfo> exchangeInfo = restClient.getExchangeInfo(environment, overrideBaseUrl);
        List<BinanceDtos.Ticker24h> tickers = restClient.get24hrTickers(environment, overrideBaseUrl);
        List<BinanceDtos.BookTicker> books = restClient.getBookTickers(environment, overrideBaseUrl);

        Map<String, BinanceDtos.Ticker24h> tickerMap = tickers.stream()
                .collect(Collectors.toMap(BinanceDtos.Ticker24h::symbol, t -> t, (a, b) -> a));
        Map<String, BinanceDtos.BookTicker> bookMap = books.stream()
                .collect(Collectors.toMap(BinanceDtos.BookTicker::symbol, b -> b, (a, b) -> a));

        Set<String> activeSymbols = tradeRepository.findByCompletedAtIsNullAndStatusNot("ABORTED_BEFORE_FILL").stream()
                .filter(t -> environment.name().equals(t.getEnvironment()))
                .map(TradeEntity::getSymbol)
                .collect(Collectors.toSet());

        List<CandidateEvaluation> preliminaryPass = new ArrayList<>();
        List<MarketSnapshotEntity> allSnapshots = new ArrayList<>();
        List<EligibilityDecisionEntity> decisionLogs = new ArrayList<>();

        for (BinanceDtos.ExchangeSymbolInfo sym : exchangeInfo) {
            if (!"USDT".equalsIgnoreCase(sym.quoteAsset())) {
                continue;
            }
            if (isExcludedSuffix(sym.baseAsset(), thresholds.excludedSuffixes())) {
                continue;
            }

            BinanceDtos.Ticker24h ticker = tickerMap.get(sym.symbol());
            BinanceDtos.BookTicker book = bookMap.get(sym.symbol());

            List<String> exclusions = new ArrayList<>();
            Map<String, Object> filterResults = new LinkedHashMap<>();

            // Quality check
            MarketDataValidator.ValidationResult dataCheck = marketDataValidator.validate(ticker, book, staleMs, now);
            filterResults.put("marketDataValid", dataCheck.valid());
            if (!dataCheck.valid()) {
                exclusions.add(dataCheck.reason());
            }

            // Filter 1: Delisted / Suspended status
            boolean statusOk = "TRADING".equalsIgnoreCase(sym.status()) && sym.spotTradingAllowed();
            filterResults.put("statusTrading", statusOk);
            if (!statusOk) {
                exclusions.add("Symbol status is " + sym.status() + " or spot trading disallowed.");
            }

            BigDecimal quoteVol = ticker != null && ticker.quoteVolume() != null ? ticker.quoteVolume() : BigDecimal.ZERO;
            // Filter 2: Minimum 24h Trading Volume (USDT)
            boolean volumeOk = quoteVol.compareTo(thresholds.minQuoteVolumeUsdt()) >= 0;
            filterResults.put("minVolumePass", volumeOk);
            if (!volumeOk) {
                exclusions.add("24h quote volume (" + quoteVol.toPlainString()
                        + " USDT) below minimum " + thresholds.minQuoteVolumeUsdt().toPlainString() + " USDT.");
            }

            // Filter 3: Spread Filter
            BigDecimal spreadPct = null;
            boolean spreadOk = false;
            if (book != null && book.askPrice() != null && book.askPrice().compareTo(BigDecimal.ZERO) > 0
                    && book.bidPrice() != null && book.bidPrice().compareTo(BigDecimal.ZERO) > 0) {
                spreadPct = book.askPrice().subtract(book.bidPrice())
                        .divide(book.askPrice(), 8, RoundingMode.HALF_UP)
                        .multiply(HUNDRED);
                spreadOk = spreadPct.compareTo(thresholds.maxSpreadPct()) <= 0;
            }
            filterResults.put("spreadPass", spreadOk);
            if (!spreadOk) {
                exclusions.add("Bid/ask spread exceeds maximum " + thresholds.maxSpreadPct().toPlainString() + "%.");
            }

            // Filter 4: Abnormal Volatility Filter
            BigDecimal intradayRangePct = BigDecimal.ZERO;
            boolean volatilityOk = false;
            if (ticker != null && ticker.priceChangePercent() != null) {
                BigDecimal absChange = ticker.priceChangePercent().abs();
                if (ticker.lowPrice() != null && ticker.lowPrice().compareTo(BigDecimal.ZERO) > 0
                        && ticker.highPrice() != null) {
                    intradayRangePct = ticker.highPrice().subtract(ticker.lowPrice())
                            .divide(ticker.lowPrice(), 8, RoundingMode.HALF_UP)
                            .multiply(HUNDRED);
                }
                volatilityOk = absChange.compareTo(thresholds.maxAbs24hChangePct()) <= 0
                        && intradayRangePct.compareTo(thresholds.maxIntradayRangePct()) <= 0;
            }
            filterResults.put("volatilityPass", volatilityOk);
            if (!volatilityOk) {
                exclusions.add("Abnormal volatility exceeds configured thresholds.");
            }

            // Filter 5: All 4 buy levels exchange-rule validation
            BigDecimal priceForCheck = book != null && book.askPrice() != null && book.askPrice().compareTo(BigDecimal.ZERO) > 0
                    ? book.askPrice()
                    : (ticker != null ? ticker.lastPrice() : null);
            ExchangeFilterValidator.ValidationResult levelCheck =
                    exchangeFilterValidator.validateAllFourLevels(sym, strategy.getLevel1AmountUsdt(), priceForCheck);
            filterResults.put("all4LevelsPass", levelCheck.passed());
            if (!levelCheck.passed()) {
                exclusions.add("4-level exchange rules failed: " + levelCheck.failureReason());
            }

            MarketSnapshotEntity snap = new MarketSnapshotEntity();
            snap.setEnvironment(environment.name());
            snap.setSymbol(sym.symbol());
            snap.setLastPrice(ticker != null ? ticker.lastPrice() : null);
            snap.setPriceChange24hPct(ticker != null ? ticker.priceChangePercent() : null);
            snap.setQuoteVolume24hUsdt(quoteVol);
            snap.setBestBid(book != null ? book.bidPrice() : null);
            snap.setBestAsk(book != null ? book.askPrice() : null);
            snap.setSpreadPct(spreadPct);
            snap.setVolatilityMetric(intradayRangePct);
            snap.setExchangeStatus(sym.status());
            snap.setAll4LevelsFilterPass(levelCheck.passed());
            snap.setMarketTimestamp(ticker != null && ticker.closeTimeMs() > 0
                    ? Instant.ofEpochMilli(ticker.closeTimeMs()) : now);
            snap.setReceivedAt(now);
            snap.setConfigVersion(strategy.getVersionNumber());

            if (exclusions.isEmpty()) {
                preliminaryPass.add(new CandidateEvaluation(sym, ticker, book, snap, filterResults, exclusions));
            } else {
                snap.setEligible(false);
                snap.setPriorityRank(null);
                snap.setInTop3(false);
                snap.setExclusionReasonsJson(toJson(exclusions));
                allSnapshots.add(snap);
                decisionLogs.add(buildDecision(environment, sym.symbol(), false, filterResults, exclusions, strategy.getVersionNumber(), now));
            }
        }

        // Sort preliminary candidates by 24h decline first before bounded depth probing
        preliminaryPass.sort(candidateComparator());

        BigDecimal level4Amount = strategy.getLevel1AmountUsdt().multiply(BigDecimal.valueOf(27));
        BigDecimal requiredDepthUsdt = level4Amount.multiply(thresholds.minDepthMultipleOfL4());

        List<CandidateEvaluation> finalEligible = new ArrayList<>();
        int depthProbes = 0;
        for (CandidateEvaluation candidate : preliminaryPass) {
            if (depthProbes < MAX_DEPTH_PROBES_PER_SCAN) {
                depthProbes++;
                try {
                    BinanceDtos.OrderBookDepth depth = restClient.getOrderBookDepth(
                            environment, overrideBaseUrl, candidate.symbolInfo().symbol(), 20
                    );
                    BigDecimal executableAskDepthUsdt = computeExecutableAskDepth(
                            depth, candidate.book().askPrice(), thresholds.depthWindowPct()
                    );
                    candidate.snapshot().setExecutableDepthUsdt(executableAskDepthUsdt);
                    boolean depthOk = executableAskDepthUsdt.compareTo(requiredDepthUsdt) >= 0;
                    candidate.filterResults().put("minLiquidityDepthPass", depthOk);
                    if (!depthOk) {
                        candidate.exclusions().add("Executable ask depth (" + executableAskDepthUsdt.toPlainString()
                                + " USDT) below required " + requiredDepthUsdt.toPlainString() + " USDT.");
                    }
                } catch (Exception ex) {
                    candidate.filterResults().put("minLiquidityDepthPass", false);
                    candidate.exclusions().add("Order-book depth unavailable: " + ex.getMessage());
                }
            } else {
                candidate.filterResults().put("minLiquidityDepthPass", false);
                candidate.exclusions().add("Deferred beyond max depth probe cap.");
            }

            boolean isEligible = candidate.exclusions().isEmpty();
            candidate.snapshot().setEligible(isEligible);
            candidate.snapshot().setExclusionReasonsJson(toJson(candidate.exclusions()));
            allSnapshots.add(candidate.snapshot());
            decisionLogs.add(buildDecision(
                    environment,
                    candidate.symbolInfo().symbol(),
                    isEligible,
                    candidate.filterResults(),
                    candidate.exclusions(),
                    strategy.getVersionNumber(),
                    now
            ));
            if (isEligible) {
                finalEligible.add(candidate);
            }
        }

        // Section 5.1 & 5.2: Deterministic ranking (most negative 24h % first) and Dynamic Top 3 excluding active trades
        finalEligible.sort(candidateComparator());
        int rank = 1;
        int top3Assigned = 0;
        for (CandidateEvaluation eligible : finalEligible) {
            MarketSnapshotEntity snap = eligible.snapshot();
            snap.setPriorityRank(rank++);
            boolean isActive = activeSymbols.contains(snap.getSymbol());
            if (!isActive && top3Assigned < 3) {
                snap.setInTop3(true);
                top3Assigned++;
            } else {
                snap.setInTop3(false);
            }
        }

        snapshotRepository.saveAll(allSnapshots);
        eligibilityDecisionRepository.saveAll(decisionLogs);

        long latencyMs = (System.nanoTime() - startNanos) / 1_000_000L;
        updateHealth("BINANCE_PUBLIC_REST", "UP", latencyMs, now);
        updateHealth("MARKET_SCANNER", "UP", latencyMs, now);

        log.debug("Market scan completed for {}: {} evaluated, {} eligible, {} in Top 3 ({} ms)",
                environment, allSnapshots.size(), finalEligible.size(), top3Assigned, latencyMs);

        return new ScanSummary(
                environment.name(),
                allSnapshots.size(),
                finalEligible.size(),
                top3Assigned,
                now
        );
    }

    @Transactional(readOnly = true)
    public MarketViewResponse getMarketView(TradingEnvironment environment) {
        List<MarketSnapshotEntity> all = snapshotRepository
                .findByEnvironmentOrderByEligibleDescPriorityRankAscSymbolAsc(environment.name());
        List<MarketSnapshotDto> eligible = all.stream()
                .filter(MarketSnapshotEntity::isEligible)
                .map(this::toDto)
                .toList();
        List<MarketSnapshotDto> top3 = eligible.stream()
                .filter(MarketSnapshotDto::inTop3)
                .toList();
        List<MarketSnapshotDto> excluded = all.stream()
                .filter(s -> !s.isEligible())
                .limit(100)
                .map(this::toDto)
                .toList();

        return new MarketViewResponse(
                environment.name(),
                all.size(),
                eligible.size(),
                top3,
                eligible,
                excluded
        );
    }

    private BigDecimal computeExecutableAskDepth(
            BinanceDtos.OrderBookDepth depth,
            BigDecimal bestAsk,
            BigDecimal windowPct
    ) {
        if (depth == null || depth.asks() == null || bestAsk == null || bestAsk.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal maxPrice = bestAsk.multiply(BigDecimal.ONE.add(windowPct.divide(HUNDRED, 8, RoundingMode.HALF_UP)));
        BigDecimal totalUsdt = BigDecimal.ZERO;
        for (BinanceDtos.PriceLevel level : depth.asks()) {
            if (level.price().compareTo(maxPrice) <= 0) {
                totalUsdt = totalUsdt.add(level.price().multiply(level.qty()));
            }
        }
        return totalUsdt;
    }

    private static Comparator<CandidateEvaluation> candidateComparator() {
        return Comparator
                .comparing((CandidateEvaluation c) -> c.ticker().priceChangePercent())
                .thenComparing((CandidateEvaluation c) -> c.ticker().quoteVolume(), Comparator.reverseOrder())
                .thenComparing(c -> c.symbolInfo().symbol());
    }

    private static boolean isExcludedSuffix(String baseAsset, Set<String> excludedSuffixes) {
        if (baseAsset == null) return true;
        String upper = baseAsset.toUpperCase();
        for (String suffix : excludedSuffixes) {
            if (upper.endsWith(suffix.toUpperCase())) {
                return true;
            }
        }
        return false;
    }

    private ScannerThresholds loadThresholds() {
        Map<String, OwnerDecisionGateEntity> gates = decisionGateRepository.findAll().stream()
                .collect(Collectors.toMap(OwnerDecisionGateEntity::getDecisionKey, g -> g));

        BigDecimal minVol = readDecimal(gates.get("MIN_24H_VOLUME_USDT"), "minQuoteVolumeUsdt", new BigDecimal("1000000"));
        BigDecimal maxSpread = readDecimal(gates.get("MAX_SPREAD_PCT"), "maxSpreadPct", new BigDecimal("0.50"));
        BigDecimal maxAbsChange = readDecimal(gates.get("ABNORMAL_VOLATILITY"), "maxAbs24hChangePct", new BigDecimal("60.0"));
        BigDecimal maxIntraday = readDecimal(gates.get("ABNORMAL_VOLATILITY"), "maxIntradayRangePct", new BigDecimal("40.0"));
        BigDecimal depthWindow = readDecimal(gates.get("MIN_LIQUIDITY_DEPTH"), "depthWindowPct", new BigDecimal("1.0"));
        BigDecimal minDepthMult = readDecimal(gates.get("MIN_LIQUIDITY_DEPTH"), "minDepthMultipleOfL4", new BigDecimal("2.0"));

        Set<String> excludedSuffixes = new HashSet<>(List.of("UP", "DOWN", "BULL", "BEAR"));
        OwnerDecisionGateEntity universeGate = gates.get("USDT_SYMBOL_UNIVERSE");
        if (universeGate != null) {
            JsonNode node = effectiveJson(universeGate);
            if (node != null && node.has("excludedSuffixes") && node.get("excludedSuffixes").isArray()) {
                Set<String> custom = new HashSet<>();
                node.get("excludedSuffixes").forEach(el -> custom.add(el.asText()));
                if (!custom.isEmpty()) {
                    excludedSuffixes = custom;
                }
            }
        }

        return new ScannerThresholds(minVol, maxSpread, maxAbsChange, maxIntraday, depthWindow, minDepthMult, excludedSuffixes);
    }

    private BigDecimal readDecimal(OwnerDecisionGateEntity gate, String field, BigDecimal fallback) {
        if (gate == null) return fallback;
        JsonNode node = effectiveJson(gate);
        if (node != null && node.hasNonNull(field)) {
            return new BigDecimal(node.get(field).asText());
        }
        return fallback;
    }

    private JsonNode effectiveJson(OwnerDecisionGateEntity gate) {
        try {
            JsonNode cfg = objectMapper.readTree(gate.getConfiguredValueJson());
            if (cfg != null && cfg.size() > 0) {
                return cfg;
            }
            return objectMapper.readTree(gate.getDemoDefaultJson());
        } catch (Exception ex) {
            return null;
        }
    }

    private EligibilityDecisionEntity buildDecision(
            TradingEnvironment env,
            String symbol,
            boolean eligible,
            Map<String, Object> filterResults,
            List<String> exclusions,
            int configVersion,
            Instant now
    ) {
        EligibilityDecisionEntity d = new EligibilityDecisionEntity();
        d.setEnvironment(env.name());
        d.setSymbol(symbol);
        d.setEligible(eligible);
        d.setFilterResultsJson(toJson(filterResults));
        d.setExclusionReasonsJson(toJson(exclusions));
        d.setConfigVersion(configVersion);
        d.setEvaluatedAt(now);
        return d;
    }

    private void updateHealth(String component, String status, long latencyMs, Instant now) {
        SystemHealthEntity health = systemHealthRepository.findById(component).orElseGet(() -> {
            SystemHealthEntity e = new SystemHealthEntity();
            e.setComponent(component);
            return e;
        });
        health.setStatus(status);
        health.setLatencyMs(latencyMs);
        health.setLastSuccessAt(now);
        health.setErrorCode(null);
        health.setErrorMessage(null);
        health.setObservedAt(now);
        systemHealthRepository.save(health);
    }

    private MarketSnapshotDto toDto(MarketSnapshotEntity s) {
        List<String> reasons;
        try {
            reasons = objectMapper.readValue(
                    s.getExclusionReasonsJson(),
                    objectMapper.getTypeFactory().constructCollectionType(List.class, String.class)
            );
        } catch (Exception ex) {
            reasons = List.of();
        }
        return new MarketSnapshotDto(
                s.getSymbol(),
                s.getLastPrice(),
                s.getPriceChange24hPct(),
                s.getQuoteVolume24hUsdt(),
                s.getBestBid(),
                s.getBestAsk(),
                s.getSpreadPct(),
                s.getExecutableDepthUsdt(),
                s.getVolatilityMetric(),
                s.getExchangeStatus(),
                s.isAll4LevelsFilterPass(),
                s.isEligible(),
                reasons,
                s.getPriorityRank(),
                s.isInTop3(),
                s.getReceivedAt()
        );
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            return "[]";
        }
    }

    private record ScannerThresholds(
            BigDecimal minQuoteVolumeUsdt,
            BigDecimal maxSpreadPct,
            BigDecimal maxAbs24hChangePct,
            BigDecimal maxIntradayRangePct,
            BigDecimal depthWindowPct,
            BigDecimal minDepthMultipleOfL4,
            Set<String> excludedSuffixes
    ) {}

    private record CandidateEvaluation(
            BinanceDtos.ExchangeSymbolInfo symbolInfo,
            BinanceDtos.Ticker24h ticker,
            BinanceDtos.BookTicker book,
            MarketSnapshotEntity snapshot,
            Map<String, Object> filterResults,
            List<String> exclusions
    ) {}

    public record ScanSummary(
            String environment,
            int evaluatedCount,
            int eligibleCount,
            int top3Count,
            Instant scannedAt
    ) {}

    public record MarketSnapshotDto(
            String symbol,
            BigDecimal lastPrice,
            BigDecimal priceChange24hPct,
            BigDecimal quoteVolume24hUsdt,
            BigDecimal bestBid,
            BigDecimal bestAsk,
            BigDecimal spreadPct,
            BigDecimal executableDepthUsdt,
            BigDecimal volatilityMetric,
            String exchangeStatus,
            boolean all4LevelsFilterPass,
            boolean eligible,
            List<String> exclusionReasons,
            Integer priorityRank,
            boolean inTop3,
            Instant receivedAt
    ) {}

    public record MarketViewResponse(
            String environment,
            int totalScanned,
            int eligibleCount,
            List<MarketSnapshotDto> top3,
            List<MarketSnapshotDto> eligibleList,
            List<MarketSnapshotDto> excludedSample
    ) {}
}
