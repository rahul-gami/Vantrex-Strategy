package com.tradebotai.exchange;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradebotai.config.SecretMaskingConverter;
import com.tradebotai.config.TradeBotProperties;
import com.tradebotai.domain.enums.AuthMethod;
import com.tradebotai.domain.enums.TradingEnvironment;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@Component
public class BinanceRestClient {

    private static final Logger log = LoggerFactory.getLogger(BinanceRestClient.class);
    private static final MediaType EMPTY_FORM = MediaType.get("application/x-www-form-urlencoded");

    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final BinanceEnvironmentRegistry environmentRegistry;
    private final BinanceRequestSigner signer;
    private final long recvWindowMs;
    private final boolean liveEnabled;

    private final Map<TradingEnvironment, Long> clockOffsetsMs = new ConcurrentHashMap<>();
    private final Map<TradingEnvironment, Instant> rateLimitUntil = new ConcurrentHashMap<>();
    private final Map<TradingEnvironment, CachedExchangeInfo> exchangeInfoCache = new ConcurrentHashMap<>();
    private final AtomicInteger lastUsedWeight1m = new AtomicInteger(0);

    private record CachedExchangeInfo(Map<String, BinanceDtos.ExchangeSymbolInfo> bySymbol, Instant fetchedAt) {}

    public BinanceRestClient(
            TradeBotProperties properties,
            ObjectMapper objectMapper,
            BinanceEnvironmentRegistry environmentRegistry,
            BinanceRequestSigner signer
    ) {
        TradeBotProperties.BinanceConfig cfg = properties.binance();
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(cfg != null ? cfg.connectTimeoutMs() : 5000, TimeUnit.MILLISECONDS)
                .readTimeout(cfg != null ? cfg.readTimeoutMs() : 10000, TimeUnit.MILLISECONDS)
                .writeTimeout(cfg != null ? cfg.writeTimeoutMs() : 10000, TimeUnit.MILLISECONDS)
                .build();
        this.objectMapper = objectMapper;
        this.environmentRegistry = environmentRegistry;
        this.signer = signer;
        this.recvWindowMs = cfg != null ? cfg.recvWindowMs() : 5000L;
        this.liveEnabled = properties.live() != null && properties.live().enabled();
    }

    public int getLastUsedWeight1m() {
        return lastUsedWeight1m.get();
    }

    public long getClockOffsetMs(TradingEnvironment env) {
        return clockOffsetsMs.getOrDefault(env, 0L);
    }

    public Instant getRateLimitUntil(TradingEnvironment env) {
        return rateLimitUntil.get(env);
    }

    public long syncServerTime(TradingEnvironment env, String overrideBaseUrl) {
        long localBefore = System.currentTimeMillis();
        JsonNode root = executePublicGet(env, overrideBaseUrl, "/api/v3/time", Map.of());
        long localAfter = System.currentTimeMillis();
        long serverTime = root.path("serverTime").asLong();
        long localMid = (localBefore + localAfter) / 2L;
        long offset = serverTime - localMid;
        clockOffsetsMs.put(env, offset);
        return offset;
    }

    public List<BinanceDtos.ExchangeSymbolInfo> getExchangeInfo(TradingEnvironment env, String overrideBaseUrl) {
        JsonNode root = executePublicGet(env, overrideBaseUrl, "/api/v3/exchangeInfo", Map.of());
        List<BinanceDtos.ExchangeSymbolInfo> list = parseExchangeSymbolInfos(root);
        Map<String, BinanceDtos.ExchangeSymbolInfo> map = new ConcurrentHashMap<>();
        for (BinanceDtos.ExchangeSymbolInfo info : list) {
            map.put(info.symbol().toUpperCase(), info);
        }
        exchangeInfoCache.put(env, new CachedExchangeInfo(map, Instant.now()));
        return list;
    }

    public BinanceDtos.ExchangeSymbolInfo getCachedOrFetchSymbolInfo(
            TradingEnvironment env,
            String overrideBaseUrl,
            String symbol
    ) {
        CachedExchangeInfo cached = exchangeInfoCache.get(env);
        if (cached != null && Instant.now().minusSeconds(60).isBefore(cached.fetchedAt())) {
            BinanceDtos.ExchangeSymbolInfo hit = cached.bySymbol().get(symbol.toUpperCase());
            if (hit != null) {
                return hit;
            }
        }
        return getSymbolExchangeInfo(env, overrideBaseUrl, symbol);
    }

    public void invalidateExchangeInfoCache(TradingEnvironment env) {
        exchangeInfoCache.remove(env);
    }

    public void seedSymbolInfoForTest(TradingEnvironment env, BinanceDtos.ExchangeSymbolInfo info) {
        exchangeInfoCache.compute(env, (k, existing) -> {
            Map<String, BinanceDtos.ExchangeSymbolInfo> map = existing != null
                    ? new ConcurrentHashMap<>(existing.bySymbol())
                    : new ConcurrentHashMap<>();
            map.put(info.symbol().toUpperCase(), info);
            return new CachedExchangeInfo(map, Instant.now());
        });
    }

    public BinanceDtos.ExchangeSymbolInfo getSymbolExchangeInfo(
            TradingEnvironment env,
            String overrideBaseUrl,
            String symbol
    ) {
        JsonNode root = executePublicGet(env, overrideBaseUrl, "/api/v3/exchangeInfo", Map.of("symbol", symbol));
        List<BinanceDtos.ExchangeSymbolInfo> list = parseExchangeSymbolInfos(root);
        return list.stream()
                .filter(s -> symbol.equalsIgnoreCase(s.symbol()))
                .findFirst()
                .orElseThrow(() -> new BinanceApiException(
                        BinanceApiException.ErrorCategory.EXCHANGE_REJECTED,
                        400,
                        -1121,
                        "Symbol not found in Binance Exchange Information: " + symbol,
                        (Long) null
                ));
    }

    public BigDecimal getSymbolPrice(TradingEnvironment env, String overrideBaseUrl, String symbol) {
        JsonNode root = executePublicGet(env, overrideBaseUrl, "/api/v3/ticker/price", Map.of("symbol", symbol));
        return dec(root, "price");
    }

    private List<BinanceDtos.ExchangeSymbolInfo> parseExchangeSymbolInfos(JsonNode root) {
        List<BinanceDtos.ExchangeSymbolInfo> result = new ArrayList<>();
        for (JsonNode sym : root.path("symbols")) {
            BigDecimal minPrice = BigDecimal.ZERO;
            BigDecimal maxPrice = BigDecimal.ZERO;
            BigDecimal tickSize = BigDecimal.ZERO;
            BigDecimal minQty = BigDecimal.ZERO;
            BigDecimal maxQty = BigDecimal.ZERO;
            BigDecimal stepSize = BigDecimal.ZERO;
            BigDecimal marketMinQty = BigDecimal.ZERO;
            BigDecimal marketMaxQty = BigDecimal.ZERO;
            BigDecimal marketStepSize = BigDecimal.ZERO;
            BigDecimal minNotional = BigDecimal.ZERO;
            BigDecimal maxNotional = new BigDecimal("999999999999");

            for (JsonNode f : sym.path("filters")) {
                String filterType = f.path("filterType").asText("");
                switch (filterType) {
                    case "PRICE_FILTER" -> {
                        minPrice = dec(f, "minPrice");
                        maxPrice = dec(f, "maxPrice");
                        tickSize = dec(f, "tickSize");
                    }
                    case "LOT_SIZE" -> {
                        minQty = dec(f, "minQty");
                        maxQty = dec(f, "maxQty");
                        stepSize = dec(f, "stepSize");
                    }
                    case "MARKET_LOT_SIZE" -> {
                        marketMinQty = dec(f, "minQty");
                        marketMaxQty = dec(f, "maxQty");
                        marketStepSize = dec(f, "stepSize");
                    }
                    case "NOTIONAL" -> {
                        minNotional = dec(f, "minNotional");
                        if (f.hasNonNull("maxNotional")) {
                            maxNotional = dec(f, "maxNotional");
                        }
                    }
                    case "MIN_NOTIONAL" -> {
                        if (minNotional.compareTo(BigDecimal.ZERO) == 0) {
                            minNotional = dec(f, "minNotional");
                        }
                    }
                    default -> {}
                }
            }

            result.add(new BinanceDtos.ExchangeSymbolInfo(
                    sym.path("symbol").asText(),
                    sym.path("status").asText(),
                    sym.path("baseAsset").asText(),
                    sym.path("quoteAsset").asText(),
                    sym.path("isSpotTradingAllowed").asBoolean(true),
                    minPrice, maxPrice, tickSize,
                    minQty, maxQty, stepSize,
                    marketMinQty.compareTo(BigDecimal.ZERO) > 0 ? marketMinQty : minQty,
                    marketMaxQty.compareTo(BigDecimal.ZERO) > 0 ? marketMaxQty : maxQty,
                    marketStepSize.compareTo(BigDecimal.ZERO) > 0 ? marketStepSize : stepSize,
                    minNotional, maxNotional
            ));
        }
        return result;
    }

    public List<BinanceDtos.Ticker24h> get24hrTickers(TradingEnvironment env, String overrideBaseUrl) {
        JsonNode root = executePublicGet(env, overrideBaseUrl, "/api/v3/ticker/24hr", Map.of());
        List<BinanceDtos.Ticker24h> list = new ArrayList<>();
        for (JsonNode n : root) {
            list.add(new BinanceDtos.Ticker24h(
                    n.path("symbol").asText(),
                    dec(n, "lastPrice"),
                    dec(n, "priceChangePercent"),
                    dec(n, "highPrice"),
                    dec(n, "lowPrice"),
                    dec(n, "quoteVolume"),
                    n.path("closeTime").asLong(0L)
            ));
        }
        return list;
    }

    public List<BinanceDtos.BookTicker> getBookTickers(TradingEnvironment env, String overrideBaseUrl) {
        JsonNode root = executePublicGet(env, overrideBaseUrl, "/api/v3/ticker/bookTicker", Map.of());
        List<BinanceDtos.BookTicker> list = new ArrayList<>();
        for (JsonNode n : root) {
            list.add(new BinanceDtos.BookTicker(
                    n.path("symbol").asText(),
                    dec(n, "bidPrice"),
                    dec(n, "bidQty"),
                    dec(n, "askPrice"),
                    dec(n, "askQty")
            ));
        }
        return list;
    }

    public BinanceDtos.OrderBookDepth getOrderBookDepth(
            TradingEnvironment env,
            String overrideBaseUrl,
            String symbol,
            int limit
    ) {
        JsonNode root = executePublicGet(env, overrideBaseUrl, "/api/v3/depth", Map.of(
                "symbol", symbol,
                "limit", String.valueOf(limit)
        ));
        return new BinanceDtos.OrderBookDepth(
                root.path("lastUpdateId").asLong(0L),
                parseLevels(root.path("bids")),
                parseLevels(root.path("asks"))
        );
    }

    public BinanceDtos.AccountInfo getAccountInfo(
            TradingEnvironment env,
            String overrideBaseUrl,
            AuthMethod authMethod,
            String apiKey,
            String secretMaterial
    ) {
        JsonNode root = executeSigned(env, overrideBaseUrl, "GET", "/api/v3/account", Map.of(),
                authMethod, apiKey, secretMaterial);
        List<String> perms = new ArrayList<>();
        for (JsonNode p : root.path("permissions")) {
            perms.add(p.asText());
        }
        List<BinanceDtos.BalanceEntry> balances = new ArrayList<>();
        for (JsonNode b : root.path("balances")) {
            BigDecimal free = dec(b, "free");
            BigDecimal locked = dec(b, "locked");
            if (free.compareTo(BigDecimal.ZERO) > 0 || locked.compareTo(BigDecimal.ZERO) > 0
                    || "USDT".equalsIgnoreCase(b.path("asset").asText())) {
                balances.add(new BinanceDtos.BalanceEntry(b.path("asset").asText(), free, locked));
            }
        }
        return new BinanceDtos.AccountInfo(
                root.path("canTrade").asBoolean(false),
                root.path("canWithdraw").asBoolean(false),
                root.path("canDeposit").asBoolean(false),
                root.path("accountType").asText("SPOT"),
                perms,
                balances
        );
    }

    public void testSpotOrderPermission(
            TradingEnvironment env,
            String overrideBaseUrl,
            AuthMethod authMethod,
            String apiKey,
            String secretMaterial,
            String symbol,
            BigDecimal quoteOrderQty
    ) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("symbol", symbol);
        params.put("side", "BUY");
        params.put("type", "MARKET");
        params.put("quoteOrderQty", quoteOrderQty.toPlainString());
        executeSigned(env, overrideBaseUrl, "POST", "/api/v3/order/test", params, authMethod, apiKey, secretMaterial);
    }

    public BinanceDtos.OrderResponse placeSpotOrder(
            TradingEnvironment env,
            String overrideBaseUrl,
            AuthMethod authMethod,
            String apiKey,
            String secretMaterial,
            Map<String, String> orderParams
    ) {
        if (env.isLiveRealMoney() && !liveEnabled) {
            throw new BinanceApiException(
                    BinanceApiException.ErrorCategory.PERMISSION_DENIED,
                    403,
                    -1,
                    "LIVE real-money order execution is blocked because TRADEBOT_LIVE_ENABLED is false.",
                    (Long) null
            );
        }
        Map<String, String> params = new LinkedHashMap<>(orderParams);
        params.putIfAbsent("newOrderRespType", "FULL");
        JsonNode root = executeSigned(env, overrideBaseUrl, "POST", "/api/v3/order", params,
                authMethod, apiKey, secretMaterial);
        return toOrderResponse(root);
    }

    public BinanceDtos.OrderResponse queryOrderByClientOrderId(
            TradingEnvironment env,
            String overrideBaseUrl,
            AuthMethod authMethod,
            String apiKey,
            String secretMaterial,
            String symbol,
            String origClientOrderId
    ) {
        JsonNode root = executeSigned(env, overrideBaseUrl, "GET", "/api/v3/order",
                Map.of("symbol", symbol, "origClientOrderId", origClientOrderId),
                authMethod, apiKey, secretMaterial);
        return toOrderResponse(root);
    }

    public BinanceDtos.OrderResponse cancelOrderByClientOrderId(
            TradingEnvironment env,
            String overrideBaseUrl,
            AuthMethod authMethod,
            String apiKey,
            String secretMaterial,
            String symbol,
            String origClientOrderId
    ) {
        JsonNode root = executeSigned(env, overrideBaseUrl, "DELETE", "/api/v3/order",
                Map.of("symbol", symbol, "origClientOrderId", origClientOrderId),
                authMethod, apiKey, secretMaterial);
        return toOrderResponse(root);
    }

    public List<BinanceDtos.OrderResponse> getOpenOrders(
            TradingEnvironment env,
            String overrideBaseUrl,
            AuthMethod authMethod,
            String apiKey,
            String secretMaterial,
            String symbol
    ) {
        Map<String, String> params = symbol != null ? Map.of("symbol", symbol) : Map.of();
        JsonNode root = executeSigned(env, overrideBaseUrl, "GET", "/api/v3/openOrders", params,
                authMethod, apiKey, secretMaterial);
        List<BinanceDtos.OrderResponse> list = new ArrayList<>();
        for (JsonNode n : root) {
            list.add(toOrderResponse(n));
        }
        return list;
    }

    public List<BinanceDtos.AccountTrade> getMyTrades(
            TradingEnvironment env,
            String overrideBaseUrl,
            AuthMethod authMethod,
            String apiKey,
            String secretMaterial,
            String symbol,
            Long orderId
    ) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("symbol", symbol);
        if (orderId != null) {
            params.put("orderId", String.valueOf(orderId));
        }
        JsonNode root = executeSigned(env, overrideBaseUrl, "GET", "/api/v3/myTrades", params,
                authMethod, apiKey, secretMaterial);
        List<BinanceDtos.AccountTrade> trades = new ArrayList<>();
        for (JsonNode n : root) {
            trades.add(new BinanceDtos.AccountTrade(
                    n.path("id").asLong(),
                    n.path("orderId").asLong(),
                    n.path("symbol").asText(),
                    dec(n, "price"),
                    dec(n, "qty"),
                    dec(n, "quoteQty"),
                    dec(n, "commission"),
                    n.path("commissionAsset").asText("USDT"),
                    Instant.ofEpochMilli(n.path("time").asLong()),
                    n.path("isBuyer").asBoolean(),
                    n.path("isMaker").asBoolean()
            ));
        }
        return trades;
    }

    private JsonNode executePublicGet(
            TradingEnvironment env,
            String overrideBaseUrl,
            String path,
            Map<String, String> params
    ) {
        assertNotRateLimited(env);
        String baseUrl = resolveBaseUrl(env, overrideBaseUrl);
        HttpUrl.Builder urlBuilder = HttpUrl.parse(baseUrl + path).newBuilder();
        params.forEach(urlBuilder::addQueryParameter);
        String url = urlBuilder.build().toString();
        if (overrideBaseUrl == null) {
            environmentRegistry.getProfile(env).assertAllowedUrl(url);
        }
        Request request = new Request.Builder().url(url).get().build();
        return executeHttp(env, request);
    }

    private JsonNode executeSigned(
            TradingEnvironment env,
            String overrideBaseUrl,
            String method,
            String path,
            Map<String, String> params,
            AuthMethod authMethod,
            String apiKey,
            String secretMaterial
    ) {
        try {
            return executeSignedAttempt(env, overrideBaseUrl, method, path, params, authMethod, apiKey, secretMaterial);
        } catch (BinanceApiException ex) {
            if (ex.getCategory() == BinanceApiException.ErrorCategory.CLOCK_DRIFT) {
                try {
                    syncServerTime(env, overrideBaseUrl);
                } catch (Exception ignored) {
                    throw ex;
                }
                if ("GET".equals(method)) {
                    return executeSignedAttempt(env, overrideBaseUrl, method, path, params, authMethod, apiKey, secretMaterial);
                }
            }
            throw ex;
        }
    }

    private JsonNode executeSignedAttempt(
            TradingEnvironment env,
            String overrideBaseUrl,
            String method,
            String path,
            Map<String, String> params,
            AuthMethod authMethod,
            String apiKey,
            String secretMaterial
    ) {
        assertNotRateLimited(env);
        String baseUrl = resolveBaseUrl(env, overrideBaseUrl);
        Map<String, String> signedParams = new LinkedHashMap<>(params);
        signedParams.put("recvWindow", String.valueOf(recvWindowMs));
        long timestamp = System.currentTimeMillis() + clockOffsetsMs.getOrDefault(env, 0L);
        signedParams.put("timestamp", String.valueOf(timestamp));

        String queryPayload = signedParams.entrySet().stream()
                .map(e -> encode(e.getKey()) + "=" + encode(e.getValue()))
                .collect(Collectors.joining("&"));
        String signature = signer.sign(authMethod, queryPayload, secretMaterial);
        String fullQuery = queryPayload + "&signature=" + encode(signature);
        String url = baseUrl + path + "?" + fullQuery;

        if (overrideBaseUrl == null) {
            environmentRegistry.getProfile(env).assertAllowedUrl(url);
        }

        Request.Builder builder = new Request.Builder()
                .url(url)
                .header("X-MBX-APIKEY", apiKey.trim());

        switch (method) {
            case "GET" -> builder.get();
            case "POST" -> builder.post(RequestBody.create("", EMPTY_FORM));
            case "DELETE" -> builder.delete();
            default -> throw new IllegalArgumentException("Unsupported HTTP method: " + method);
        }

        return executeHttp(env, builder.build());
    }

    private void assertNotRateLimited(TradingEnvironment env) {
        Instant until = rateLimitUntil.get(env);
        if (until != null && Instant.now().isBefore(until)) {
            long waitSec = Math.max(1L, until.getEpochSecond() - Instant.now().getEpochSecond());
            throw new BinanceApiException(
                    BinanceApiException.ErrorCategory.RATE_LIMIT,
                    429,
                    -1003,
                    "Binance rate-limit cooldown active for " + env + "; retry after " + waitSec + "s.",
                    waitSec
            );
        }
    }

    private JsonNode executeHttp(TradingEnvironment env, Request request) {
        try (Response response = httpClient.newCall(request).execute()) {
            String weightHeader = response.header("X-MBX-USED-WEIGHT-1M");
            if (weightHeader != null) {
                try {
                    lastUsedWeight1m.set(Integer.parseInt(weightHeader.trim()));
                } catch (NumberFormatException ignored) {}
            }

            String body = response.body() != null ? response.body().string() : "{}";
            if (response.isSuccessful()) {
                return objectMapper.readTree(body);
            }

            Long retryAfter = parseLongHeader(response.header("Retry-After"));
            int binanceCode = 0;
            String binanceMsg = body;
            try {
                JsonNode err = objectMapper.readTree(body);
                binanceCode = err.path("code").asInt(0);
                binanceMsg = err.path("msg").asText(body);
            } catch (Exception ignored) {}

            BinanceApiException.ErrorCategory category = classifyError(response.code(), binanceCode);
            if (category == BinanceApiException.ErrorCategory.RATE_LIMIT) {
                long cooldownSec = (retryAfter != null && retryAfter > 0) ? retryAfter : 15L;
                rateLimitUntil.put(env, Instant.now().plusSeconds(cooldownSec));
            }
            if (category == BinanceApiException.ErrorCategory.CLOCK_DRIFT) {
                log.warn("Binance timestamp clock drift detected (code={})", binanceCode);
            }
            throw new BinanceApiException(
                    category,
                    response.code(),
                    binanceCode,
                    SecretMaskingConverter.mask(binanceMsg),
                    retryAfter
            );
        } catch (SocketTimeoutException ex) {
            throw new BinanceApiException(
                    BinanceApiException.ErrorCategory.TIMEOUT_UNCERTAIN,
                    0,
                    0,
                    "Binance request timed out (outcome uncertain; reconcile before retry)",
                    ex
            );
        } catch (IOException ex) {
            throw new BinanceApiException(
                    BinanceApiException.ErrorCategory.TRANSIENT_SERVER,
                    0,
                    0,
                    "Binance network I/O error: " + ex.getMessage(),
                    ex
            );
        }
    }

    private BinanceApiException.ErrorCategory classifyError(int httpStatus, int binanceCode) {
        if (httpStatus == 429 || httpStatus == 418) {
            return BinanceApiException.ErrorCategory.RATE_LIMIT;
        }
        if (binanceCode == -1021) {
            return BinanceApiException.ErrorCategory.CLOCK_DRIFT;
        }
        if (binanceCode == -2014 || binanceCode == -1022) {
            return BinanceApiException.ErrorCategory.PERMANENT_AUTH;
        }
        if (binanceCode == -2015 || httpStatus == 401 || httpStatus == 403) {
            return BinanceApiException.ErrorCategory.PERMISSION_DENIED;
        }
        if (httpStatus >= 500) {
            return BinanceApiException.ErrorCategory.TRANSIENT_SERVER;
        }
        return BinanceApiException.ErrorCategory.EXCHANGE_REJECTED;
    }

    private String resolveBaseUrl(TradingEnvironment env, String overrideBaseUrl) {
        if (overrideBaseUrl != null && !overrideBaseUrl.isBlank()) {
            return overrideBaseUrl.endsWith("/")
                    ? overrideBaseUrl.substring(0, overrideBaseUrl.length() - 1)
                    : overrideBaseUrl;
        }
        return environmentRegistry.getProfile(env).restBaseUrl();
    }

    private List<BinanceDtos.PriceLevel> parseLevels(JsonNode arrayNode) {
        List<BinanceDtos.PriceLevel> levels = new ArrayList<>();
        for (JsonNode entry : arrayNode) {
            if (entry.isArray() && entry.size() >= 2) {
                levels.add(new BinanceDtos.PriceLevel(
                        new BigDecimal(entry.get(0).asText()),
                        new BigDecimal(entry.get(1).asText())
                ));
            }
        }
        return levels;
    }

    private BinanceDtos.OrderResponse toOrderResponse(JsonNode root) {
        List<BinanceDtos.OrderFill> fills = new ArrayList<>();
        for (JsonNode f : root.path("fills")) {
            fills.add(new BinanceDtos.OrderFill(
                    f.path("tradeId").asLong(),
                    dec(f, "price"),
                    dec(f, "qty"),
                    dec(f, "commission"),
                    f.path("commissionAsset").asText("USDT")
            ));
        }
        long ts = root.hasNonNull("transactTime")
                ? root.path("transactTime").asLong()
                : root.path("updateTime").asLong(System.currentTimeMillis());
        return new BinanceDtos.OrderResponse(
                root.path("symbol").asText(),
                root.path("orderId").asLong(),
                root.path("clientOrderId").asText(),
                Instant.ofEpochMilli(ts),
                root.path("status").asText(),
                root.path("side").asText(),
                root.path("type").asText(),
                dec(root, "origQty"),
                dec(root, "executedQty"),
                dec(root, "cummulativeQuoteQty"),
                fills,
                root.toString()
        );
    }

    private static BigDecimal dec(JsonNode node, String field) {
        String raw = node.path(field).asText("0");
        return raw.isBlank() ? BigDecimal.ZERO : new BigDecimal(raw);
    }

    private static Long parseLongHeader(String val) {
        if (val == null || val.isBlank()) return null;
        try {
            return Long.parseLong(val.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
