package com.tradebotai.execution;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradebotai.accounting.TradeAccountingService;
import com.tradebotai.config.TradeBotProperties;
import com.tradebotai.domain.enums.AuthMethod;
import com.tradebotai.domain.enums.SlotStatus;
import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.exchange.ApiConnectionService;
import com.tradebotai.exchange.BinanceEnvironmentRegistry;
import com.tradebotai.exchange.BinanceRequestSigner;
import com.tradebotai.exchange.BinanceRestClient;
import com.tradebotai.monitoring.AuditEventService;
import com.tradebotai.persistence.entity.ApiConnectionEntity;
import com.tradebotai.persistence.entity.OrderIntentEntity;
import com.tradebotai.persistence.entity.TradeEntity;
import com.tradebotai.persistence.entity.TradingSlotEntity;
import com.tradebotai.persistence.repo.ApiConnectionRepository;
import com.tradebotai.persistence.repo.CapitalReservationRepository;
import com.tradebotai.persistence.repo.ExchangeOrderRepository;
import com.tradebotai.persistence.repo.FillRepository;
import com.tradebotai.persistence.repo.MarketSnapshotRepository;
import com.tradebotai.persistence.repo.OrderIntentRepository;
import com.tradebotai.persistence.repo.TradeEventRepository;
import com.tradebotai.persistence.repo.TradeRepository;
import com.tradebotai.persistence.repo.TradingSlotRepository;
import com.tradebotai.security.AesGcmSecretEncryptor;
import com.tradebotai.strategy.FourLevelStrategyEngine;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ExecutionEngineServiceTest {

    private MockWebServer server;
    private ExecutionEngineService executionEngine;
    private List<OrderIntentEntity> savedIntents;

    @BeforeEach
    void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        savedIntents = new ArrayList<>();

        ObjectMapper mapper = new ObjectMapper();
        TradeBotProperties props = new TradeBotProperties(
                new TradeBotProperties.LiveConfig(false),
                new TradeBotProperties.CryptoConfig("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="),
                new TradeBotProperties.CorsConfig(List.of("http://localhost:5173")),
                new TradeBotProperties.AuthConfig("admin", "secret"),
                new TradeBotProperties.BinanceConfig(500, 500, 500, 5000, 1000, 30000, 15000)
        );
        AesGcmSecretEncryptor encryptor = new AesGcmSecretEncryptor(props);
        byte[] iv = encryptor.generateIv();
        UUID connId = UUID.randomUUID();
        String aad = "SPOT_TESTNET:" + connId;

        ApiConnectionEntity conn = new ApiConnectionEntity();
        conn.setId(connId);
        conn.setEnvironment(TradingEnvironment.SPOT_TESTNET);
        conn.setAuthMethod(AuthMethod.HMAC);
        conn.setEncryptionIv(iv);
        conn.setEncryptedApiKey(encryptor.encrypt("test_api_key_1234", iv, aad));
        conn.setEncryptedSecretMaterial(encryptor.encrypt("test_secret_1234", iv, aad));

        BinanceRestClient restClient = new BinanceRestClient(
                props, mapper, new BinanceEnvironmentRegistry(), new BinanceRequestSigner()
        );

        OrderIntentRepository intentRepo = proxy(OrderIntentRepository.class, (m, a) -> switch (m) {
            case "findById" -> savedIntents.stream()
                    .filter(i -> i.getId().equals(a[0]))
                    .findFirst();
            case "findByIdempotencyKey" -> savedIntents.stream()
                    .filter(i -> i.getIdempotencyKey().equals(a[0]))
                    .findFirst();
            case "save" -> {
                OrderIntentEntity e = (OrderIntentEntity) a[0];
                savedIntents.removeIf(x -> x.getId().equals(e.getId()));
                savedIntents.add(e);
                yield e;
            }
            default -> null;
        });
        ExchangeOrderRepository exOrderRepo = proxy(ExchangeOrderRepository.class, (m, a) ->
                "findByOrderIntentId".equals(m) ? Optional.empty() : (a != null && a.length > 0 ? a[0] : null));
        TradeEntity stubTrade = new TradeEntity();
        stubTrade.setId(UUID.randomUUID());
        stubTrade.setEnvironment("SPOT_TESTNET");
        stubTrade.setSymbol("SOLUSDT");
        stubTrade.setSlotNumber((short) 1);

        TradeRepository tradeRepo = proxy(TradeRepository.class, (m, a) ->
                "findById".equals(m) ? Optional.of(stubTrade) : (a != null && a.length > 0 ? a[0] : null));
        TradingSlotRepository slotRepo = proxy(TradingSlotRepository.class, (m, a) ->
                "findById".equals(m) ? Optional.of(new TradingSlotEntity()) : (a != null && a.length > 0 ? a[0] : null));
        CapitalReservationRepository resRepo = proxy(CapitalReservationRepository.class, (m, a) -> Optional.empty());
        ApiConnectionRepository connRepo = proxy(ApiConnectionRepository.class, (m, a) -> Optional.of(conn));
        FillRepository fillRepo = proxy(FillRepository.class, (m, a) ->
                "findByEnvironmentAndSymbolAndBinanceTradeId".equals(m) ? Optional.empty() : List.of());
        MarketSnapshotRepository snapRepo = proxy(MarketSnapshotRepository.class, (m, a) -> Optional.empty());
        TradeEventRepository eventRepo = proxy(TradeEventRepository.class, (m, a) -> a != null && a.length > 0 ? a[0] : null);

        ApiConnectionService apiConnService = new ApiConnectionService(
                connRepo, null, encryptor, new BinanceRequestSigner(), restClient, null, null,
                new AuditEventService(eventRepo), mapper
        );
        TradeAccountingService accounting = new TradeAccountingService(
                fillRepo, tradeRepo, resRepo, snapRepo, new FourLevelStrategyEngine()
        );

        executionEngine = new ExecutionEngineService(
                intentRepo, exOrderRepo, tradeRepo, slotRepo, resRepo, connRepo,
                apiConnService, restClient, accounting, new AuditEventService(eventRepo)
        );
    }

    @AfterEach
    void tearDown() throws Exception {
        server.shutdown();
    }

    @Test
    void marksUnknownOutcomeOn5xxTimeoutAndReconcilesWithoutDuplicateOrder() {
        String baseUrl = server.url("/").toString().replaceAll("/$", "");
        TradeEntity trade = new TradeEntity();
        trade.setId(UUID.randomUUID());
        trade.setSlotNumber((short) 1);
        trade.setEnvironment("SPOT_TESTNET");
        trade.setSymbol("SOLUSDT");

        // 1. Binance returns 503 during order submission -> must become UNKNOWN_OUTCOME (not duplicate!)
        server.enqueue(new MockResponse().setResponseCode(503).setBody("{\"code\":-1001,\"msg\":\"Internal error\"}"));

        OrderIntentEntity intent = executionEngine.submitMarketBuy(
                trade, 1, new BigDecimal("100"), "trade-1-L1", baseUrl
        );
        assertThat(intent.getState()).isEqualTo("UNKNOWN_OUTCOME");

        // 2. Calling submitMarketBuy with same idempotencyKey returns existing intent without hitting Binance
        OrderIntentEntity deduplicated = executionEngine.submitMarketBuy(
                trade, 1, new BigDecimal("100"), "trade-1-L1", baseUrl
        );
        assertThat(deduplicated.getId()).isEqualTo(intent.getId());
        assertThat(server.getRequestCount()).isEqualTo(1);

        // 3. Reconcile by querying clientOrderId
        server.enqueue(new MockResponse().setBody("""
                {
                  "symbol":"SOLUSDT","orderId":777,"clientOrderId":"%s","transactTime":1700000000000,
                  "status":"FILLED","side":"BUY","type":"MARKET","origQty":"1.00","executedQty":"1.00",
                  "cummulativeQuoteQty":"100.00"
                }
                """.formatted(intent.getClientOrderId())));
        server.enqueue(new MockResponse().setBody("""
                [{"id":9001,"orderId":777,"symbol":"SOLUSDT","price":"100.00","qty":"1.00",
                  "quoteQty":"100.00","commission":"0.10","commissionAsset":"USDT","time":1700000000000,"isBuyer":true,"isMaker":false}]
                """));

        OrderIntentEntity reconciled = executionEngine.reconcileUnknownIntent(intent, null, baseUrl);
        assertThat(reconciled.getState()).isEqualTo("FILLED");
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
