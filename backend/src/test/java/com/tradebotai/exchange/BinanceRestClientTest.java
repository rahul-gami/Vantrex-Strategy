package com.tradebotai.exchange;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradebotai.config.TradeBotProperties;
import com.tradebotai.domain.enums.AuthMethod;
import com.tradebotai.domain.enums.TradingEnvironment;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BinanceRestClientTest {

    private MockWebServer server;
    private BinanceRestClient client;

    @BeforeEach
    void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        TradeBotProperties props = new TradeBotProperties(
                new TradeBotProperties.LiveConfig(false),
                new TradeBotProperties.CryptoConfig("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="),
                new TradeBotProperties.CorsConfig(List.of("http://localhost:5173")),
                new TradeBotProperties.AuthConfig("admin", "secret"),
                new TradeBotProperties.BinanceConfig(2000, 2000, 2000, 5000, 1000, 30000, 15000)
        );
        client = new BinanceRestClient(props, new ObjectMapper(), new BinanceEnvironmentRegistry(), new BinanceRequestSigner());
    }

    @AfterEach
    void tearDown() throws Exception {
        server.shutdown();
    }

    @Test
    void parsesExchangeInfoFiltersAndSyncsClock() {
        String baseUrl = server.url("/").toString().replaceAll("/$", "");
        server.enqueue(new MockResponse().setBody("{\"serverTime\": " + System.currentTimeMillis() + "}"));
        server.enqueue(new MockResponse()
                .addHeader("X-MBX-USED-WEIGHT-1M", "14")
                .setBody("""
                        {
                          "symbols": [
                            {
                              "symbol": "BTCUSDT",
                              "status": "TRADING",
                              "baseAsset": "BTC",
                              "quoteAsset": "USDT",
                              "isSpotTradingAllowed": true,
                              "filters": [
                                {"filterType": "PRICE_FILTER", "minPrice": "0.01", "maxPrice": "1000000", "tickSize": "0.01"},
                                {"filterType": "LOT_SIZE", "minQty": "0.00001", "maxQty": "9000", "stepSize": "0.00001"},
                                {"filterType": "NOTIONAL", "minNotional": "5.00", "maxNotional": "9000000"}
                              ]
                            }
                          ]
                        }
                        """));

        client.syncServerTime(TradingEnvironment.SPOT_TESTNET, baseUrl);
        List<BinanceDtos.ExchangeSymbolInfo> info = client.getExchangeInfo(TradingEnvironment.SPOT_TESTNET, baseUrl);

        assertThat(info).hasSize(1);
        assertThat(info.getFirst().symbol()).isEqualTo("BTCUSDT");
        assertThat(info.getFirst().minNotional()).isEqualByComparingTo(new BigDecimal("5.00"));
        assertThat(client.getLastUsedWeight1m()).isEqualTo(14);
    }

    @Test
    void signsPrivateAccountRequestAndMapsRateLimitOrAuthErrors() throws Exception {
        String baseUrl = server.url("/").toString().replaceAll("/$", "");
        server.enqueue(new MockResponse().setBody("""
                {
                  "canTrade": true,
                  "canWithdraw": false,
                  "permissions": ["SPOT"],
                  "balances": [
                    {"asset": "USDT", "free": "12500.50", "locked": "100.00"}
                  ]
                }
                """));

        BinanceDtos.AccountInfo account = client.getAccountInfo(
                TradingEnvironment.SPOT_TESTNET,
                baseUrl,
                AuthMethod.HMAC,
                "my_api_key_123456",
                "my_secret_key_123456"
        );

        RecordedRequest req = server.takeRequest();
        assertThat(req.getHeader("X-MBX-APIKEY")).isEqualTo("my_api_key_123456");
        assertThat(req.getPath()).contains("signature=");
        assertThat(account.canTrade()).isTrue();
        assertThat(account.balances().getFirst().free()).isEqualByComparingTo("12500.50");

        server.enqueue(new MockResponse().setResponseCode(429).setBody("{\"code\": -1003, \"msg\": \"Too many requests\"}"));
        assertThatThrownBy(() -> client.getAccountInfo(
                TradingEnvironment.SPOT_TESTNET,
                baseUrl,
                AuthMethod.HMAC,
                "my_api_key_123456",
                "my_secret_key_123456"
        ))
                .isInstanceOf(BinanceApiException.class)
                .satisfies(ex -> assertThat(((BinanceApiException) ex).getCategory())
                        .isEqualTo(BinanceApiException.ErrorCategory.RATE_LIMIT));
    }
}
