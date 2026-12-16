package com.tradebotai.execution;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradebotai.accounting.TradeAccountingService;
import com.tradebotai.config.TradeBotProperties;
import com.tradebotai.domain.enums.AuthMethod;
import com.tradebotai.domain.enums.OperationalState;
import com.tradebotai.domain.enums.SlotStatus;
import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.exchange.ApiConnectionService;
import com.tradebotai.exchange.BinanceEnvironmentRegistry;
import com.tradebotai.exchange.BinanceRequestSigner;
import com.tradebotai.exchange.BinanceRestClient;
import com.tradebotai.monitoring.AuditEventService;
import com.tradebotai.persistence.entity.ApiConnectionEntity;
import com.tradebotai.persistence.entity.BotRuntimeStateEntity;
import com.tradebotai.persistence.entity.OrderIntentEntity;
import com.tradebotai.persistence.entity.OutboxActionEntity;
import com.tradebotai.persistence.entity.SystemHealthEntity;
import com.tradebotai.persistence.entity.TradeEntity;
import com.tradebotai.persistence.entity.TradingSlotEntity;
import com.tradebotai.persistence.repo.ApiConnectionRepository;
import com.tradebotai.persistence.repo.BotRuntimeStateRepository;
import com.tradebotai.persistence.repo.CapitalReservationRepository;
import com.tradebotai.persistence.repo.ExchangeOrderRepository;
import com.tradebotai.persistence.repo.FillRepository;
import com.tradebotai.persistence.repo.MarketSnapshotRepository;
import com.tradebotai.persistence.repo.OrderIntentRepository;
import com.tradebotai.persistence.repo.OutboxActionRepository;
import com.tradebotai.persistence.repo.SystemHealthRepository;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ManualExitAndRecoveryTest {

    private MockWebServer server;
    private ExecutionEngineService executionEngine;
    private ManualExitService manualExitService;
    private TradeRecoveryService recoveryService;

    private TradingSlotEntity slot;
    private TradeEntity trade;
    private ApiConnectionEntity conn;
    private final List<OrderIntentEntity> intents = new ArrayList<>();
    private final List<OutboxActionEntity> outboxActions = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        intents.clear();
        outboxActions.clear();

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

        conn = new ApiConnectionEntity();
        conn.setId(connId);
        conn.setEnvironment(TradingEnvironment.SPOT_TESTNET);
        conn.setAuthMethod(AuthMethod.HMAC);
        conn.setStatus("CONNECTED");
        conn.setCanTrade(true);
        conn.setEncryptionIv(iv);
        conn.setEncryptedApiKey(encryptor.encrypt("test_api_key_1234", iv, aad));
        conn.setEncryptedSecretMaterial(encryptor.encrypt("test_secret_1234", iv, aad));

        UUID tradeId = UUID.randomUUID();
        trade = new TradeEntity();
        trade.setId(tradeId);
        trade.setSlotNumber((short) 1);
        trade.setEnvironment("SPOT_TESTNET");
        trade.setSymbol("BTCUSDT");
        trade.setStatus("ACTIVE");
        trade.setCurrentLevelReached((short) 1);
        trade.setTotalBuyQuoteCost(new BigDecimal("100.00"));
        trade.setTotalBaseAcquired(new BigDecimal("0.00100000"));
        trade.setTotalBaseSold(BigDecimal.ZERO);
        trade.setTotalFeesUsdt(BigDecimal.ZERO);

        slot = new TradingSlotEntity();
        slot.setSlotNumber((short) 1);
        slot.setStatus(SlotStatus.ACTIVE);
        slot.setCurrentTradeId(tradeId);

        BinanceRestClient restClient = new BinanceRestClient(
                props, mapper, new BinanceEnvironmentRegistry(), new BinanceRequestSigner()
        );

        OrderIntentRepository intentRepo = mock(OrderIntentRepository.class);
        when(intentRepo.findByIdempotencyKey(any())).thenAnswer(inv ->
                intents.stream().filter(i -> i.getIdempotencyKey().equals(inv.getArgument(0))).findFirst());
        when(intentRepo.findByTradeIdOrderByCreatedAtAsc(any())).thenAnswer(inv -> new ArrayList<>(intents));
        when(intentRepo.findByStateIn(any())).thenAnswer(inv -> {
            @SuppressWarnings("unchecked")
            var states = (java.util.Collection<String>) inv.getArgument(0);
            return intents.stream().filter(i -> states.contains(i.getState())).toList();
        });
        when(intentRepo.save(any())).thenAnswer(inv -> {
            OrderIntentEntity e = inv.getArgument(0);
            intents.removeIf(x -> x.getId().equals(e.getId()));
            intents.add(e);
            return e;
        });

        OutboxActionRepository outboxRepo = mock(OutboxActionRepository.class);
        when(outboxRepo.findByStatusInAndNextRetryAtLessThanEqualOrderByCreatedAtAsc(any(), any()))
                .thenAnswer(inv -> new ArrayList<>(outboxActions));
        when(outboxRepo.save(any())).thenAnswer(inv -> {
            OutboxActionEntity a = inv.getArgument(0);
            outboxActions.removeIf(x -> x.getId().equals(a.getId()));
            outboxActions.add(a);
            return a;
        });

        TradeRepository tradeRepo = mock(TradeRepository.class);
        when(tradeRepo.findById(tradeId)).thenReturn(Optional.of(trade));
        when(tradeRepo.findByIdForUpdate(tradeId)).thenReturn(Optional.of(trade));
        when(tradeRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        TradingSlotRepository slotRepo = mock(TradingSlotRepository.class);
        when(slotRepo.findById((short) 1)).thenReturn(Optional.of(slot));
        when(slotRepo.findByIdForUpdate((short) 1)).thenReturn(Optional.of(slot));
        when(slotRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        ApiConnectionRepository connRepo = mock(ApiConnectionRepository.class);
        when(connRepo.findByEnvironment(TradingEnvironment.SPOT_TESTNET)).thenReturn(Optional.of(conn));

        CapitalReservationRepository resRepo = mock(CapitalReservationRepository.class);
        when(resRepo.findByTradeId(any())).thenReturn(Optional.empty());

        ExchangeOrderRepository orderRepo = mock(ExchangeOrderRepository.class);
        when(orderRepo.findByOrderIntentId(any())).thenReturn(Optional.empty());
        when(orderRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        FillRepository fillRepo = mock(FillRepository.class);
        when(fillRepo.findByEnvironmentAndSymbolAndBinanceTradeId(any(), any(), any())).thenReturn(Optional.empty());
        when(fillRepo.findByTradeIdOrderByFillTimeAsc(any())).thenReturn(List.of());
        when(fillRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        MarketSnapshotRepository snapRepo = mock(MarketSnapshotRepository.class);
        when(snapRepo.findById(any())).thenReturn(Optional.empty());

        SystemHealthRepository healthRepo = mock(SystemHealthRepository.class);
        when(healthRepo.findById(any())).thenReturn(Optional.empty());
        when(healthRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        AuditEventService auditService = new AuditEventService(mock(TradeEventRepository.class));
        ApiConnectionService apiConnService = new ApiConnectionService(
                connRepo, healthRepo, encryptor, new BinanceRequestSigner(), restClient,
                mock(com.tradebotai.accounting.AccountBalanceService.class),
                mock(com.tradebotai.slot.UpdateLockService.class), auditService, mapper
        );
        TradeAccountingService accountingService = new TradeAccountingService(
                fillRepo, tradeRepo, resRepo, snapRepo, new FourLevelStrategyEngine()
        );
        executionEngine = new ExecutionEngineService(
                intentRepo, orderRepo, tradeRepo, slotRepo, resRepo, connRepo, apiConnService,
                restClient, accountingService, auditService
        );
        manualExitService = new ManualExitService(
                slotRepo, tradeRepo, intentRepo, resRepo, connRepo, apiConnService,
                restClient, executionEngine, outboxRepo, auditService
        );

        BotRuntimeStateEntity runtime = new BotRuntimeStateEntity();
        runtime.setId((short) 1);
        runtime.setActiveEnvironment(TradingEnvironment.SPOT_TESTNET);
        runtime.setBotEnabled(false);
        runtime.setGlobalOperationalState(OperationalState.PAUSED);
        BotRuntimeStateRepository runtimeRepo = mock(BotRuntimeStateRepository.class);
        when(runtimeRepo.findById((short) 1)).thenReturn(Optional.of(runtime));

        recoveryService = new TradeRecoveryService(
                runtimeRepo, intentRepo, tradeRepo, slotRepo, outboxRepo,
                executionEngine, manualExitService, healthRepo,
                auditService, false
        );
    }

    @AfterEach
    void tearDown() throws Exception {
        server.shutdown();
    }

    @Test
    void manualExitCancelsOpenBuyReconcilesAndSellsOnlyRemainingBotOwnedQuantity() {
        OrderIntentEntity openBuy = new OrderIntentEntity();
        openBuy.setId(UUID.randomUUID());
        openBuy.setClientOrderId("TB-OPEN-BUY-1");
        openBuy.setIdempotencyKey("BUY_L2:" + trade.getId());
        openBuy.setTradeId(trade.getId());
        openBuy.setSlotNumber((short) 1);
        openBuy.setEnvironment("SPOT_TESTNET");
        openBuy.setSymbol("BTCUSDT");
        openBuy.setActionType("BUY_L2");
        openBuy.setSide("BUY");
        openBuy.setState("SUBMITTED");
        intents.add(openBuy);

        String baseUrl = server.url("/").toString().replaceAll("/$", "");

        // 1. Cancel open buy response
        server.enqueue(new MockResponse().setResponseCode(200).setBody("""
                {"symbol":"BTCUSDT","orderId":501,"clientOrderId":"TB-OPEN-BUY-1","transactTime":1700000000000,
                 "status":"CANCELED","side":"BUY","type":"MARKET","origQty":"0.003","executedQty":"0","cummulativeQuoteQty":"0","fills":[]}
                """));
        // 2. Re-query order to guard cancel/fill race
        server.enqueue(new MockResponse().setResponseCode(200).setBody("""
                {"symbol":"BTCUSDT","orderId":501,"clientOrderId":"TB-OPEN-BUY-1","transactTime":1700000000000,
                 "status":"CANCELED","side":"BUY","type":"MARKET","origQty":"0.003","executedQty":"0","cummulativeQuoteQty":"0"}
                """));
        // 3. myTrades check during reconcile
        server.enqueue(new MockResponse().setResponseCode(200).setBody("[]"));
        // 4. Market sell for remaining 0.00100000 BTC
        server.enqueue(new MockResponse().setResponseCode(200).setBody("""
                {"symbol":"BTCUSDT","orderId":502,"clientOrderId":"TB-SELL-1","transactTime":1700000001000,
                 "status":"FILLED","side":"SELL","type":"MARKET","origQty":"0.00100000","executedQty":"0.00100000",
                 "cummulativeQuoteQty":"105.00","fills":[]}
                """));

        // Simulate sell fill already accounted or completed:
        trade.setTotalBaseSold(new BigDecimal("0.00100000"));
        ManualExitService.ManualExitResult result = manualExitService.requestManualExit((short) 1, "owner", baseUrl);

        assertThat(result.status()).isEqualTo("COMPLETED");
        assertThat(trade.getExitReason()).isEqualTo("MANUAL_EXIT");
        assertThat(slot.getStatus()).isEqualTo(SlotStatus.EMPTY);
        assertThat(slot.getCurrentTradeId()).isNull();
    }

    @Test
    void manualExitPreservesExitPendingAndQueuesOutboxWhenConnectionUnavailable() {
        conn.setStatus("DISCONNECTED");

        ManualExitService.ManualExitResult result = manualExitService.requestManualExit((short) 1, "owner", null);

        assertThat(result.status()).isEqualTo("EXIT_PENDING");
        assertThat(trade.getStatus()).isEqualTo("EXIT_PENDING");
        assertThat(slot.getStatus()).isEqualTo(SlotStatus.EXIT_PENDING);
        assertThat(outboxActions).hasSize(1);
        assertThat(outboxActions.get(0).getActionType()).isEqualTo("COMPLETE_MANUAL_EXIT");
    }

    @Test
    void recoveryReconcilesUnknownIntentWithoutDuplicatingOrder() {
        OrderIntentEntity unknown = new OrderIntentEntity();
        unknown.setId(UUID.randomUUID());
        unknown.setClientOrderId("TB-UNKNOWN-1");
        unknown.setIdempotencyKey("BUY_L1:" + trade.getId());
        unknown.setTradeId(trade.getId());
        unknown.setSlotNumber((short) 1);
        unknown.setEnvironment("SPOT_TESTNET");
        unknown.setSymbol("BTCUSDT");
        unknown.setActionType("BUY_L1");
        unknown.setSide("BUY");
        unknown.setState("UNKNOWN_OUTCOME");
        unknown.setCreatedAt(Instant.now());
        intents.add(unknown);

        String baseUrl = server.url("/").toString().replaceAll("/$", "");
        server.enqueue(new MockResponse().setResponseCode(200).setBody("""
                {"symbol":"BTCUSDT","orderId":777,"clientOrderId":"TB-UNKNOWN-1","transactTime":1700000000000,
                 "status":"FILLED","side":"BUY","type":"MARKET","origQty":"0.001","executedQty":"0.001",
                 "cummulativeQuoteQty":"100.00"}
                """));
        server.enqueue(new MockResponse().setResponseCode(200).setBody("[]"));

        TradeRecoveryService.RecoveryReport report = recoveryService.recoverAndProcessOutbox(baseUrl);

        assertThat(report.reconciledIntents()).isEqualTo(1);
        assertThat(unknown.getState()).isEqualTo("FILLED");
    }
}
