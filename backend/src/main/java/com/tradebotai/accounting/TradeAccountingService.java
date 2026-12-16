package com.tradebotai.accounting;

import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.exchange.BinanceDtos;
import com.tradebotai.exchange.BinanceRestClient;
import com.tradebotai.persistence.entity.CapitalReservationEntity;
import com.tradebotai.persistence.entity.ExchangeOrderEntity;
import com.tradebotai.persistence.entity.FillEntity;
import com.tradebotai.persistence.entity.MarketSnapshotId;
import com.tradebotai.persistence.entity.TradeEntity;
import com.tradebotai.persistence.repo.CapitalReservationRepository;
import com.tradebotai.persistence.repo.FillRepository;
import com.tradebotai.persistence.repo.MarketSnapshotRepository;
import com.tradebotai.persistence.repo.TradeRepository;
import com.tradebotai.strategy.FourLevelStrategyEngine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Section 10 & 18.6: Ledger-based accounting from actual confirmed Binance fills.
 * Handles quote-asset (USDT), base-asset, and BNB commissions accurately without
 * subtracting estimated fee reserves as an expense.
 */
@Service
public class TradeAccountingService {

    private final FillRepository fillRepository;
    private final TradeRepository tradeRepository;
    private final CapitalReservationRepository reservationRepository;
    private final MarketSnapshotRepository marketSnapshotRepository;
    private final FourLevelStrategyEngine strategyEngine;
    private final BinanceRestClient restClient;

    public TradeAccountingService(
            FillRepository fillRepository,
            TradeRepository tradeRepository,
            CapitalReservationRepository reservationRepository,
            MarketSnapshotRepository marketSnapshotRepository,
            FourLevelStrategyEngine strategyEngine
    ) {
        this(fillRepository, tradeRepository, reservationRepository, marketSnapshotRepository, strategyEngine, null);
    }

    @Autowired
    public TradeAccountingService(
            FillRepository fillRepository,
            TradeRepository tradeRepository,
            CapitalReservationRepository reservationRepository,
            MarketSnapshotRepository marketSnapshotRepository,
            FourLevelStrategyEngine strategyEngine,
            BinanceRestClient restClient
    ) {
        this.fillRepository = fillRepository;
        this.tradeRepository = tradeRepository;
        this.reservationRepository = reservationRepository;
        this.marketSnapshotRepository = marketSnapshotRepository;
        this.strategyEngine = strategyEngine;
        this.restClient = restClient;
    }

    @Transactional
    public void recordConfirmedFillsAndRecompute(
            TradeEntity trade,
            ExchangeOrderEntity exchangeOrder,
            List<BinanceDtos.OrderFill> fills,
            int targetBuyLevel
    ) {
        String baseAsset = extractBaseAsset(trade.getSymbol());
        Instant fillTime = exchangeOrder.getTransactTime() != null ? exchangeOrder.getTransactTime() : Instant.now();

        for (BinanceDtos.OrderFill f : fills) {
            if (fillRepository.findByEnvironmentAndSymbolAndBinanceTradeId(
                    trade.getEnvironment(), trade.getSymbol(), f.tradeId()).isPresent()) {
                continue;
            }
            FillEntity entity = new FillEntity();
            entity.setId(UUID.randomUUID());
            entity.setExchangeOrderPk(exchangeOrder.getId());
            entity.setTradeId(trade.getId());
            entity.setEnvironment(trade.getEnvironment());
            entity.setBinanceTradeId(f.tradeId());
            entity.setSymbol(trade.getSymbol());
            entity.setSide(exchangeOrder.getSide());
            entity.setPrice(f.price());
            entity.setQuantity(f.qty());
            entity.setQuoteAmount(f.price().multiply(f.qty()));
            entity.setCommission(f.commission() != null ? f.commission() : BigDecimal.ZERO);
            entity.setCommissionAsset(f.commissionAsset() != null ? f.commissionAsset() : "USDT");
            applyCommissionConversion(entity, trade.getEnvironment(), baseAsset, f.price(), fillTime);
            entity.setFillTime(fillTime);
            entity.setRecordedAt(Instant.now());
            fillRepository.save(entity);
        }

        recomputeTradeTotalsFromLedger(trade, baseAsset, targetBuyLevel, exchangeOrder);
    }

    private void recomputeTradeTotalsFromLedger(
            TradeEntity trade,
            String baseAsset,
            int targetBuyLevel,
            ExchangeOrderEntity latestOrder
    ) {
        List<FillEntity> allFills = fillRepository.findByTradeIdOrderByFillTimeAsc(trade.getId());

        BigDecimal totalBuyQuote = BigDecimal.ZERO;
        BigDecimal totalBaseAcquired = BigDecimal.ZERO;
        BigDecimal totalBaseSold = BigDecimal.ZERO;
        BigDecimal totalSellQuote = BigDecimal.ZERO;
        BigDecimal totalFeesUsdt = BigDecimal.ZERO;

        boolean hasUnavailableFeeConversion = false;
        for (FillEntity fill : allFills) {
            if ("UNAVAILABLE".equals(fill.getConversionSource()) && fill.getCommission().compareTo(BigDecimal.ZERO) > 0) {
                hasUnavailableFeeConversion = true;
            }
            totalFeesUsdt = totalFeesUsdt.add(fill.getCommissionUsdtEquivalent());
            if ("BUY".equalsIgnoreCase(fill.getSide())) {
                totalBuyQuote = totalBuyQuote.add(fill.getQuoteAmount());
                BigDecimal netBase = fill.getQuantity();
                if (baseAsset.equalsIgnoreCase(fill.getCommissionAsset())) {
                    netBase = netBase.subtract(fill.getCommission()).max(BigDecimal.ZERO);
                }
                totalBaseAcquired = totalBaseAcquired.add(netBase);
            } else {
                totalBaseSold = totalBaseSold.add(fill.getQuantity());
                BigDecimal netQuote = fill.getQuoteAmount();
                if ("USDT".equalsIgnoreCase(fill.getCommissionAsset())) {
                    // Keep gross quote proceeds separate from commission in ledger
                    netQuote = fill.getQuoteAmount();
                }
                totalSellQuote = totalSellQuote.add(netQuote);
            }
        }

        trade.setTotalBuyQuoteCost(totalBuyQuote);
        trade.setTotalBaseAcquired(totalBaseAcquired);
        trade.setTotalBaseSold(totalBaseSold);
        trade.setTotalSellQuoteProceeds(totalSellQuote);
        trade.setTotalFeesUsdt(totalFeesUsdt);

        if (totalBaseAcquired.compareTo(BigDecimal.ZERO) > 0 && totalBuyQuote.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal weightedAvg = strategyEngine.weightedAverageBuyPrice(totalBuyQuote, totalBaseAcquired);
            trade.setWeightedAvgBuyPrice(weightedAvg);
            trade.setProfitExitTriggerPrice(strategyEngine.profitExitTriggerPrice(weightedAvg));
        }

        if ("BUY".equalsIgnoreCase(latestOrder.getSide())
                && targetBuyLevel >= 1
                && targetBuyLevel <= 4
                && latestOrder.getExecutedQty().compareTo(BigDecimal.ZERO) > 0
                && ("FILLED".equalsIgnoreCase(latestOrder.getExchangeStatus())
                        || "CANCELED".equalsIgnoreCase(latestOrder.getExchangeStatus())
                        || "CANCELLED".equalsIgnoreCase(latestOrder.getExchangeStatus())
                        || "EXPIRED".equalsIgnoreCase(latestOrder.getExchangeStatus())
                        || latestOrder.getExecutedQty().compareTo(latestOrder.getOrigQty()) >= 0)) {
            BigDecimal levelAvgPrice = latestOrder.getCummulativeQuoteQty()
                    .divide(latestOrder.getExecutedQty(), 18, RoundingMode.HALF_UP);
            if (targetBuyLevel > trade.getCurrentLevelReached()) {
                trade.setCurrentLevelReached((short) targetBuyLevel);
            }
            switch (targetBuyLevel) {
                case 1 -> trade.setLevel1FillPrice(levelAvgPrice);
                case 2 -> trade.setLevel2FillPrice(levelAvgPrice);
                case 3 -> trade.setLevel3FillPrice(levelAvgPrice);
                case 4 -> {
                    trade.setLevel4FillPrice(levelAvgPrice);
                    trade.setEmergencyExitTriggerPrice(strategyEngine.emergencyExitTriggerPrice(levelAvgPrice));
                }
                default -> {}
            }
            if (targetBuyLevel < 4) {
                trade.setNextBuyBasisPrice(levelAvgPrice);
                trade.setNextBuyTriggerPrice(strategyEngine.nextBuyTriggerPrice(levelAvgPrice));
            } else {
                trade.setNextBuyBasisPrice(null);
                trade.setNextBuyTriggerPrice(null);
            }
        }

        if (totalSellQuote.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal grossPnl = totalSellQuote.subtract(totalBuyQuote);
            BigDecimal netPnl = grossPnl.subtract(totalFeesUsdt);
            trade.setGrossPnlUsdt(grossPnl);
            trade.setNetPnlUsdt(netPnl);
        }

        if (hasUnavailableFeeConversion) {
            trade.setReconciliationStatus("DISCREPANCY");
        }
        tradeRepository.save(trade);

        final BigDecimal deployedQuote = totalBuyQuote;
        final BigDecimal feesUsdt = totalFeesUsdt;
        reservationRepository.findByTradeId(trade.getId()).ifPresent(res -> {
            res.setDeployedPrincipalUsdt(deployedQuote);
            res.setActualFeesUsdt(feesUsdt);
            if (feesUsdt.compareTo(res.getFeeReserveUsdt()) > 0
                    && !"RELEASED".equals(res.getStatus())) {
                res.setStatus("SHORTFALL_BLOCKED");
            }
            reservationRepository.save(res);
        });
    }

    private void applyCommissionConversion(
            FillEntity entity,
            String environment,
            String baseAsset,
            BigDecimal fillPrice,
            Instant fillTime
    ) {
        BigDecimal comm = entity.getCommission();
        if (comm.compareTo(BigDecimal.ZERO) <= 0) {
            entity.setCommissionUsdtEquivalent(BigDecimal.ZERO);
            return;
        }
        String asset = entity.getCommissionAsset();
        if ("USDT".equalsIgnoreCase(asset)) {
            entity.setCommissionUsdtEquivalent(comm);
            entity.setConversionRate(BigDecimal.ONE);
            entity.setConversionSource("DIRECT_USDT");
            entity.setConversionTimestamp(fillTime);
        } else if (baseAsset.equalsIgnoreCase(asset)) {
            entity.setCommissionUsdtEquivalent(comm.multiply(fillPrice));
            entity.setConversionRate(fillPrice);
            entity.setConversionSource("FILL_EXECUTION_PRICE");
            entity.setConversionTimestamp(fillTime);
        } else {
            String pair = asset.toUpperCase() + "USDT";
            BigDecimal rate = marketSnapshotRepository
                    .findById(new MarketSnapshotId(environment, pair))
                    .map(s -> s.getLastPrice())
                    .orElse(BigDecimal.ZERO);
            String source = rate.compareTo(BigDecimal.ZERO) > 0 ? "MARKET_SNAPSHOT_" + pair : "UNAVAILABLE";
            if (rate.compareTo(BigDecimal.ZERO) <= 0 && restClient != null) {
                try {
                    BigDecimal liveRate = restClient.getSymbolPrice(TradingEnvironment.valueOf(environment), null, pair);
                    if (liveRate != null && liveRate.compareTo(BigDecimal.ZERO) > 0) {
                        rate = liveRate;
                        source = "BINANCE_TICKER_" + pair;
                    }
                } catch (Exception ignored) {
                    // Leave UNAVAILABLE so discrepancy is flagged visibly
                }
            }
            entity.setCommissionUsdtEquivalent(comm.multiply(rate));
            entity.setConversionRate(rate);
            entity.setConversionSource(source);
            entity.setConversionTimestamp(fillTime);
        }
    }

    private static String extractBaseAsset(String symbol) {
        if (symbol != null && symbol.endsWith("USDT") && symbol.length() > 4) {
            return symbol.substring(0, symbol.length() - 4);
        }
        return symbol;
    }
}
