package com.tradebotai.scanner;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradebotai.config.TradeBotProperties;
import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.exchange.BinanceEnvironmentRegistry;
import com.tradebotai.exchange.BinanceRequestSigner;
import com.tradebotai.exchange.BinanceRestClient;
import com.tradebotai.persistence.entity.MarketSnapshotEntity;
import com.tradebotai.persistence.entity.StrategyConfigEntity;
import com.tradebotai.persistence.entity.SystemHealthEntity;
import com.tradebotai.persistence.entity.TradeEntity;
import com.tradebotai.persistence.repo.EligibilityDecisionRepository;
import com.tradebotai.persistence.repo.MarketSnapshotRepository;
import com.tradebotai.persistence.repo.OwnerDecisionGateRepository;
import com.tradebotai.persistence.repo.StrategyConfigRepository;
import com.tradebotai.persistence.repo.SystemHealthRepository;
import com.tradebotai.persistence.repo.TradeRepository;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class MarketScannerServiceTest {

    private MockWebServer server;
    private MarketScannerService scannerService;
    private List<MarketSnapshotEntity> savedSnapshots;

    @BeforeEach
    void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        savedSnapshots = new ArrayList<>();

        ObjectMapper objectMapper = new ObjectMapper();
        TradeBotProperties props = new TradeBotProperties(
                new TradeBotProperties.LiveConfig(false),
                new TradeBotProperties.CryptoConfig("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="),
                new TradeBotProperties.CorsConfig(List.of("http://localhost:5173")),
                new TradeBotProperties.AuthConfig("admin", "secret"),
                new TradeBotProperties.BinanceConfig(2000, 2000, 2000, 5000, 1000, 30000, 60000)
        );
        BinanceRestClient restClient = new BinanceRestClient(
                props, objectMapper, new BinanceEnvironmentRegistry(), new BinanceRequestSigner()
        );

        StrategyConfigEntity strategy = new StrategyConfigEntity();
        strategy.setVersionNumber(1);
        strategy.setLevel1AmountUsdt(new BigDecimal("100"));

        TradeEntity activeTrade = new TradeEntity();
        activeTrade.setEnvironment(TradingEnvironment.SPOT_TESTNET.name());
        activeTrade.setSymbol("ADAUSDT");

        StrategyConfigRepository strategyRepo = proxy(StrategyConfigRepository.class, (m, a) ->
                "findFirstByIsActiveTrue".equals(m) ? Optional.of(strategy) : Optional.empty());
        OwnerDecisionGateRepository gateRepo = proxy(OwnerDecisionGateRepository.class, (m, a) -> List.of());
        TradeRepository tradeRepo = proxy(TradeRepository.class, (m, a) ->
                "findByCompletedAtIsNullAndStatusNot".equals(m) ? List.of(activeTrade) : List.of());
        MarketSnapshotRepository snapshotRepo = proxy(MarketSnapshotRepository.class, (m, a) -> {
            if ("saveAll".equals(m) && a != null && a[0] instanceof Iterable<?> it) {
                it.forEach(item -> savedSnapshots.add((MarketSnapshotEntity) item));
                return savedSnapshots;
            }
            return List.of();
        });
        EligibilityDecisionRepository decisionRepo = proxy(EligibilityDecisionRepository.class, (m, a) -> List.of());
        SystemHealthRepository healthRepo = proxy(SystemHealthRepository.class, (m, a) ->
                "findById".equals(m) ? Optional.of(new SystemHealthEntity()) : null);

        scannerService = new MarketScannerService(
                restClient,
                new ExchangeFilterValidator(),
                new MarketDataValidator(),
                snapshotRepo,
                decisionRepo,
                strategyRepo,
                gateRepo,
                tradeRepo,
                healthRepo,
                props,
                objectMapper
        );
    }

    @AfterEach
    void tearDown() throws Exception {
        server.shutdown();
    }

    @Test
    void filtersRanksMostNegativeFirstAndExcludesActiveTradeFromTop3() {
        String baseUrl = server.url("/").toString().replaceAll("/$", "");
        long nowMs = System.currentTimeMillis();

        server.enqueue(new MockResponse().setBody("""
                {
                  "symbols": [
                    {"symbol":"ADAUSDT","status":"TRADING","baseAsset":"ADA","quoteAsset":"USDT","isSpotTradingAllowed":true,
                     "filters":[{"filterType":"PRICE_FILTER","minPrice":"0.001","maxPrice":"1000","tickSize":"0.001"},
                                {"filterType":"LOT_SIZE","minQty":"1","maxQty":"1000000","stepSize":"1"},
                                {"filterType":"NOTIONAL","minNotional":"5","maxNotional":"9000000"}]},
                    {"symbol":"SOLUSDT","status":"TRADING","baseAsset":"SOL","quoteAsset":"USDT","isSpotTradingAllowed":true,
                     "filters":[{"filterType":"PRICE_FILTER","minPrice":"0.01","maxPrice":"10000","tickSize":"0.01"},
                                {"filterType":"LOT_SIZE","minQty":"0.01","maxQty":"100000","stepSize":"0.01"},
                                {"filterType":"NOTIONAL","minNotional":"5","maxNotional":"9000000"}]},
                    {"symbol":"XRPUSDT","status":"TRADING","baseAsset":"XRP","quoteAsset":"USDT","isSpotTradingAllowed":true,
                     "filters":[{"filterType":"PRICE_FILTER","minPrice":"0.0001","maxPrice":"1000","tickSize":"0.0001"},
                                {"filterType":"LOT_SIZE","minQty":"1","maxQty":"1000000","stepSize":"1"},
                                {"filterType":"NOTIONAL","minNotional":"5","maxNotional":"9000000"}]},
                    {"symbol":"DOTUSDT","status":"TRADING","baseAsset":"DOT","quoteAsset":"USDT","isSpotTradingAllowed":true,
                     "filters":[{"filterType":"PRICE_FILTER","minPrice":"0.01","maxPrice":"1000","tickSize":"0.01"},
                                {"filterType":"LOT_SIZE","minQty":"0.1","maxQty":"100000","stepSize":"0.1"},
                                {"filterType":"NOTIONAL","minNotional":"5","maxNotional":"9000000"}]},
                    {"symbol":"LOWVOLUSDT","status":"TRADING","baseAsset":"LOWVOL","quoteAsset":"USDT","isSpotTradingAllowed":true,
                     "filters":[{"filterType":"PRICE_FILTER","minPrice":"0.01","maxPrice":"1000","tickSize":"0.01"},
                                {"filterType":"LOT_SIZE","minQty":"0.1","maxQty":"100000","stepSize":"0.1"},
                                {"filterType":"NOTIONAL","minNotional":"5","maxNotional":"9000000"}]}
                  ]
                }
                """));

        server.enqueue(new MockResponse().setBody("""
                [
                  {"symbol":"ADAUSDT","lastPrice":"0.50","priceChangePercent":"-18.00","highPrice":"0.61","lowPrice":"0.49","quoteVolume":"5000000","closeTime":%d},
                  {"symbol":"SOLUSDT","lastPrice":"100.00","priceChangePercent":"-12.00","highPrice":"114.00","lowPrice":"99.00","quoteVolume":"25000000","closeTime":%d},
                  {"symbol":"XRPUSDT","lastPrice":"0.60","priceChangePercent":"-7.00","highPrice":"0.65","lowPrice":"0.59","quoteVolume":"15000000","closeTime":%d},
                  {"symbol":"DOTUSDT","lastPrice":"6.00","priceChangePercent":"-3.00","highPrice":"6.20","lowPrice":"5.95","quoteVolume":"8000000","closeTime":%d},
                  {"symbol":"LOWVOLUSDT","lastPrice":"2.00","priceChangePercent":"-25.00","highPrice":"2.70","lowPrice":"1.98","quoteVolume":"100000","closeTime":%d}
                ]
                """.formatted(nowMs, nowMs, nowMs, nowMs, nowMs)));

        server.enqueue(new MockResponse().setBody("""
                [
                  {"symbol":"ADAUSDT","bidPrice":"0.4995","bidQty":"10000","askPrice":"0.5000","askQty":"10000"},
                  {"symbol":"SOLUSDT","bidPrice":"99.95","bidQty":"100","askPrice":"100.00","askQty":"100"},
                  {"symbol":"XRPUSDT","bidPrice":"0.5995","bidQty":"10000","askPrice":"0.6000","askQty":"10000"},
                  {"symbol":"DOTUSDT","bidPrice":"5.995","bidQty":"1000","askPrice":"6.00","askQty":"1000"},
                  {"symbol":"LOWVOLUSDT","bidPrice":"1.995","bidQty":"100","askPrice":"2.00","askQty":"100"}
                ]
                """));

        // Depth responses for the 4 candidates passing filters 1-5 (ADA, SOL, XRP, DOT in decline order)
        for (String price : List.of("0.50", "100.00", "0.60", "6.00")) {
            server.enqueue(new MockResponse().setBody("""
                    {"lastUpdateId":1,"bids":[],"asks":[["%s","200000"]]}
                    """.formatted(price)));
        }

        MarketScannerService.ScanSummary summary = scannerService.runScan(TradingEnvironment.SPOT_TESTNET, baseUrl);
        assertThat(summary.evaluatedCount()).isEqualTo(5);
        assertThat(summary.eligibleCount()).isEqualTo(4);
        assertThat(summary.top3Count()).isEqualTo(3);

        MarketSnapshotEntity lowVol = savedSnapshots.stream().filter(s -> "LOWVOLUSDT".equals(s.getSymbol())).findFirst().orElseThrow();
        assertThat(lowVol.isEligible()).isFalse();

        List<MarketSnapshotEntity> ranked = savedSnapshots.stream()
                .filter(MarketSnapshotEntity::isEligible)
                .sorted(java.util.Comparator.comparing(MarketSnapshotEntity::getPriorityRank))
                .toList();
        assertThat(ranked).extracting(MarketSnapshotEntity::getSymbol)
                .containsExactly("ADAUSDT", "SOLUSDT", "XRPUSDT", "DOTUSDT");

        // ADAUSDT is already in an active trade, so Top 3 must be SOLUSDT, XRPUSDT, DOTUSDT
        List<String> top3Symbols = ranked.stream().filter(MarketSnapshotEntity::isInTop3).map(MarketSnapshotEntity::getSymbol).toList();
        assertThat(top3Symbols).containsExactly("SOLUSDT", "XRPUSDT", "DOTUSDT");
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> iface, java.util.function.BiFunction<String, Object[], Object> handler) {
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[]{iface},
                (p, m, a) -> handler.apply(m.getName(), a)
        );
    }
}
