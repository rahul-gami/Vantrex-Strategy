package com.tradebotai.exchange;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class BinanceDtos {

    private BinanceDtos() {}

    public record ExchangeSymbolInfo(
            String symbol,
            String status,
            String baseAsset,
            String quoteAsset,
            boolean spotTradingAllowed,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            BigDecimal tickSize,
            BigDecimal minQty,
            BigDecimal maxQty,
            BigDecimal stepSize,
            BigDecimal marketMinQty,
            BigDecimal marketMaxQty,
            BigDecimal marketStepSize,
            BigDecimal minNotional,
            BigDecimal maxNotional
    ) {}

    public record BalanceEntry(
            String asset,
            BigDecimal free,
            BigDecimal locked
    ) {}

    public record AccountInfo(
            boolean canTrade,
            boolean canWithdraw,
            boolean canDeposit,
            String accountType,
            List<String> permissions,
            List<BalanceEntry> balances
    ) {}

    public record Ticker24h(
            String symbol,
            BigDecimal lastPrice,
            BigDecimal priceChangePercent,
            BigDecimal highPrice,
            BigDecimal lowPrice,
            BigDecimal quoteVolume,
            long closeTimeMs
    ) {}

    public record BookTicker(
            String symbol,
            BigDecimal bidPrice,
            BigDecimal bidQty,
            BigDecimal askPrice,
            BigDecimal askQty
    ) {}

    public record PriceLevel(BigDecimal price, BigDecimal qty) {}

    public record OrderBookDepth(
            long lastUpdateId,
            List<PriceLevel> bids,
            List<PriceLevel> asks
    ) {}

    public record OrderFill(
            long tradeId,
            BigDecimal price,
            BigDecimal qty,
            BigDecimal commission,
            String commissionAsset
    ) {}

    public record OrderResponse(
            String symbol,
            long orderId,
            String clientOrderId,
            Instant transactTime,
            String status,
            String side,
            String type,
            BigDecimal origQty,
            BigDecimal executedQty,
            BigDecimal cummulativeQuoteQty,
            List<OrderFill> fills,
            String rawJson
    ) {}

    public record AccountTrade(
            long id,
            long orderId,
            String symbol,
            BigDecimal price,
            BigDecimal qty,
            BigDecimal quoteQty,
            BigDecimal commission,
            String commissionAsset,
            Instant time,
            boolean buyer,
            boolean maker
    ) {}
}
