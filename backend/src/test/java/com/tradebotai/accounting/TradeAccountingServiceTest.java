package com.tradebotai.accounting;

import com.tradebotai.exchange.BinanceDtos;
import com.tradebotai.persistence.entity.CapitalReservationEntity;
import com.tradebotai.persistence.entity.ExchangeOrderEntity;
import com.tradebotai.persistence.entity.FillEntity;
import com.tradebotai.persistence.entity.MarketSnapshotEntity;
import com.tradebotai.persistence.entity.MarketSnapshotId;
import com.tradebotai.persistence.entity.TradeEntity;
import com.tradebotai.persistence.repo.CapitalReservationRepository;
import com.tradebotai.persistence.repo.FillRepository;
import com.tradebotai.persistence.repo.MarketSnapshotRepository;
import com.tradebotai.persistence.repo.TradeRepository;
import com.tradebotai.strategy.FourLevelStrategyEngine;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TradeAccountingServiceTest {

    @Test
    void computesWeightedAvgGrossAndNetPnlWithBaseAndBnbCommissions() {
        List<FillEntity> ledger = new ArrayList<>();

        TradeEntity trade = new TradeEntity();
        trade.setId(UUID.randomUUID());
        trade.setEnvironment("SPOT_TESTNET");
        trade.setSymbol("SOLUSDT");

        CapitalReservationEntity reservation = new CapitalReservationEntity();
        reservation.setTradeId(trade.getId());
        reservation.setFeeReserveUsdt(new BigDecimal("24.00"));
        reservation.setStatus("RESERVED");

        MarketSnapshotEntity bnbSnap = new MarketSnapshotEntity();
        bnbSnap.setLastPrice(new BigDecimal("600.00"));

        FillRepository fillRepo = proxy(FillRepository.class, (m, a) -> switch (m) {
            case "findByEnvironmentAndSymbolAndBinanceTradeId" ->
                    ledger.stream().filter(f -> f.getBinanceTradeId() == (long) a[2]).findFirst();
            case "save" -> {
                ledger.add((FillEntity) a[0]);
                yield a[0];
            }
            case "findByTradeIdOrderByFillTimeAsc" -> ledger;
            default -> null;
        });
        TradeRepository tradeRepo = proxy(TradeRepository.class, (m, a) -> a != null && a.length > 0 ? a[0] : null);
        CapitalReservationRepository resRepo = proxy(CapitalReservationRepository.class, (m, a) ->
                "findByTradeId".equals(m) ? Optional.of(reservation) : (a != null && a.length > 0 ? a[0] : null));
        MarketSnapshotRepository snapRepo = proxy(MarketSnapshotRepository.class, (m, a) -> {
            MarketSnapshotId id = (MarketSnapshotId) a[0];
            return "BNBUSDT".equals(id.getSymbol()) ? Optional.of(bnbSnap) : Optional.empty();
        });

        TradeAccountingService accounting = new TradeAccountingService(
                fillRepo, tradeRepo, resRepo, snapRepo, new FourLevelStrategyEngine()
        );

        // Buy Level 1: 1 SOL @ 100 USDT, fee = 0.001 SOL (base asset -> net acquired = 0.999 SOL, fee = 0.10 USDT)
        ExchangeOrderEntity buyOrder = new ExchangeOrderEntity();
        buyOrder.setId(UUID.randomUUID());
        buyOrder.setSide("BUY");
        buyOrder.setExchangeStatus("FILLED");
        buyOrder.setOrigQty(new BigDecimal("1"));
        buyOrder.setExecutedQty(new BigDecimal("1"));
        buyOrder.setCummulativeQuoteQty(new BigDecimal("100"));
        buyOrder.setTransactTime(Instant.now());

        accounting.recordConfirmedFillsAndRecompute(
                trade,
                buyOrder,
                List.of(new BinanceDtos.OrderFill(101L, new BigDecimal("100"), new BigDecimal("1"),
                        new BigDecimal("0.001"), "SOL")),
                1
        );

        assertThat(trade.getCurrentLevelReached()).isEqualTo((short) 1);
        assertThat(trade.getTotalBaseAcquired()).isEqualByComparingTo("0.999");
        assertThat(trade.getNextBuyTriggerPrice()).isEqualByComparingTo("95");

        // Sell all 0.999 SOL @ 110 USDT, fee = 0.0005 BNB (@ 600 USDT = 0.30 USDT)
        ExchangeOrderEntity sellOrder = new ExchangeOrderEntity();
        sellOrder.setId(UUID.randomUUID());
        sellOrder.setSide("SELL");
        sellOrder.setExchangeStatus("FILLED");
        sellOrder.setOrigQty(new BigDecimal("0.999"));
        sellOrder.setExecutedQty(new BigDecimal("0.999"));
        sellOrder.setCummulativeQuoteQty(new BigDecimal("109.89"));
        sellOrder.setTransactTime(Instant.now());

        accounting.recordConfirmedFillsAndRecompute(
                trade,
                sellOrder,
                List.of(new BinanceDtos.OrderFill(102L, new BigDecimal("110"), new BigDecimal("0.999"),
                        new BigDecimal("0.0005"), "BNB")),
                0
        );

        // Gross = 109.89 - 100.00 = 9.89; Total fees = 0.10 + 0.30 = 0.40; Net = 9.49
        assertThat(trade.getGrossPnlUsdt()).isEqualByComparingTo("9.89");
        assertThat(trade.getTotalFeesUsdt()).isEqualByComparingTo("0.40");
        assertThat(trade.getNetPnlUsdt()).isEqualByComparingTo("9.49");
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
