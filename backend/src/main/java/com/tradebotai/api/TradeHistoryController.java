package com.tradebotai.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.persistence.entity.ExchangeOrderEntity;
import com.tradebotai.persistence.entity.FillEntity;
import com.tradebotai.persistence.entity.MarketSnapshotEntity;
import com.tradebotai.persistence.entity.MarketSnapshotId;
import com.tradebotai.persistence.entity.OrderIntentEntity;
import com.tradebotai.persistence.entity.TradeEntity;
import com.tradebotai.persistence.entity.TradeEventEntity;
import com.tradebotai.persistence.repo.ExchangeOrderRepository;
import com.tradebotai.persistence.repo.FillRepository;
import com.tradebotai.persistence.repo.MarketSnapshotRepository;
import com.tradebotai.persistence.repo.OrderIntentRepository;
import com.tradebotai.persistence.repo.TradeEventRepository;
import com.tradebotai.persistence.repo.TradeRepository;

/**
 * Section 10: Immutable Trade History, Ledger Detail, P&L Analytics (separating realized vs unrealized),
 * and Activity/Event Log.
 */
@RestController
@RequestMapping("/api/v1")
public class TradeHistoryController {

    private final TradeRepository tradeRepository;
    private final OrderIntentRepository orderIntentRepository;
    private final ExchangeOrderRepository exchangeOrderRepository;
    private final FillRepository fillRepository;
    private final MarketSnapshotRepository marketSnapshotRepository;
    private final TradeEventRepository tradeEventRepository;

    public TradeHistoryController(
            TradeRepository tradeRepository,
            OrderIntentRepository orderIntentRepository,
            ExchangeOrderRepository exchangeOrderRepository,
            FillRepository fillRepository,
            MarketSnapshotRepository marketSnapshotRepository,
            TradeEventRepository tradeEventRepository
    ) {
        this.tradeRepository = tradeRepository;
        this.orderIntentRepository = orderIntentRepository;
        this.exchangeOrderRepository = exchangeOrderRepository;
        this.fillRepository = fillRepository;
        this.marketSnapshotRepository = marketSnapshotRepository;
        this.tradeEventRepository = tradeEventRepository;
    }

    @GetMapping("/trades")
    public List<TradeSummaryDto> listCompletedTrades(
            @RequestParam(defaultValue = "ALL") String filter,
            @RequestParam(required = false) String symbol,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size
    ) {
        Page<TradeEntity> completed = tradeRepository.findByCompletedAtIsNotNullOrderByCompletedAtDesc(
                PageRequest.of(Math.max(0, page), Math.min(200, Math.max(1, size)))
        );
        return completed.getContent().stream()
                .filter(t -> symbol == null || symbol.isBlank() || t.getSymbol().equalsIgnoreCase(symbol.trim()))
                .filter(t -> matchesFilter(t, filter))
                .map(TradeSummaryDto::from)
                .toList();
    }

    @GetMapping("/trades/{tradeId}")
    public TradeDetailDto getTradeDetail(@PathVariable UUID tradeId) {
        TradeEntity trade = tradeRepository.findById(tradeId)
                .orElseThrow(() -> new IllegalArgumentException("Trade not found: " + tradeId));
        List<OrderIntentEntity> intents = orderIntentRepository.findByTradeIdOrderByCreatedAtAsc(tradeId);
       List<ExchangeOrderEntity> orders = exchangeOrderRepository.findByTradeIdOrderByTransactTimeAsc(tradeId);
        List<FillEntity> fills = fillRepository.findByTradeIdOrderByFillTimeAsc(tradeId);
        return new TradeDetailDto(TradeSummaryDto.from(trade), intents, orders, fills);
    }

    @GetMapping("/trades/analytics/{environment}")
    public PnlAnalyticsDto getPnlAnalytics(@PathVariable TradingEnvironment environment) {
        List<TradeEntity> completed = tradeRepository.findByCompletedAtIsNotNullOrderByCompletedAtDesc().stream()
                .filter(t -> environment.name().equals(t.getEnvironment()))
                .toList();

        BigDecimal realizedNetPnl = BigDecimal.ZERO;
        BigDecimal totalRealizedFees = BigDecimal.ZERO;
        int wins = 0;
        int losses = 0;

        for (TradeEntity t : completed) {
            BigDecimal net = t.getNetPnlUsdt() != null ? t.getNetPnlUsdt() : BigDecimal.ZERO;
            realizedNetPnl = realizedNetPnl.add(net);
            if (t.getTotalFeesUsdt() != null) {
                totalRealizedFees = totalRealizedFees.add(t.getTotalFeesUsdt());
            }
            if (net.compareTo(BigDecimal.ZERO) > 0) {
                wins++;
            } else if (net.compareTo(BigDecimal.ZERO) < 0) {
                losses++;
            }
        }

        // Active unrealized P&L kept strictly separate from completed realized Net P&L
        BigDecimal activeUnrealizedPnl = BigDecimal.ZERO;
        List<TradeEntity> active = tradeRepository.findByCompletedAtIsNullAndStatusNot("ABORTED_BEFORE_FILL").stream()
                .filter(t -> environment.name().equals(t.getEnvironment()))
                .toList();
        for (TradeEntity t : active) {
            BigDecimal currentPrice = marketSnapshotRepository
                    .findById(new MarketSnapshotId(environment.name(), t.getSymbol()))
                    .map(MarketSnapshotEntity::getLastPrice)
                    .orElse(null);
            if (currentPrice != null && t.getWeightedAvgBuyPrice() != null
                    && t.getTotalBaseAcquired().compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal remBase = t.getTotalBaseAcquired().subtract(t.getTotalBaseSold()).max(BigDecimal.ZERO);
                BigDecimal remCostBasis = remBase.multiply(t.getWeightedAvgBuyPrice());
                activeUnrealizedPnl = activeUnrealizedPnl.add(remBase.multiply(currentPrice).subtract(remCostBasis));
            }
        }

        return new PnlAnalyticsDto(
                environment.name(),
                completed.size(),
                wins,
                losses,
                realizedNetPnl,
                activeUnrealizedPnl,
                totalRealizedFees
        );
    }

    @GetMapping("/events")
    public List<TradeEventEntity> listRecentEvents(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size
    ) {
        return tradeEventRepository
                .findAllByOrderByCreatedAtDescIdDesc(PageRequest.of(Math.max(0, page), Math.min(200, Math.max(1, size))))
                .getContent();
    }

    private static boolean matchesFilter(TradeEntity t, String filter) {
        if (filter == null || filter.isBlank() || "ALL".equalsIgnoreCase(filter)) {
            return true;
        }
        return switch (filter.toUpperCase()) {
            case "PROFITABLE" -> t.getNetPnlUsdt() != null && t.getNetPnlUsdt().compareTo(BigDecimal.ZERO) > 0;
            case "LOSING" -> t.getNetPnlUsdt() != null && t.getNetPnlUsdt().compareTo(BigDecimal.ZERO) < 0;
            case "MANUAL_EXIT" -> "MANUAL_EXIT".equalsIgnoreCase(t.getExitReason());
            case "EMERGENCY_EXIT" -> "EMERGENCY_EXIT".equalsIgnoreCase(t.getExitReason());
            case "PROFIT_TARGET" -> "PROFIT_TARGET".equalsIgnoreCase(t.getExitReason());
            default -> true;
        };
    }

    public record TradeSummaryDto(
            UUID id,
            int slotNumber,
            String environment,
            String symbol,
            String status,
            int currentLevelReached,
            BigDecimal totalBuyQuoteCost,
            BigDecimal totalBaseAcquired,
            BigDecimal weightedAvgBuyPrice,
            BigDecimal totalSellQuoteProceeds,
            BigDecimal totalFeesUsdt,
            BigDecimal grossPnlUsdt,
            BigDecimal netPnlUsdt,
            String exitReason,
            Instant startedAt,
            Instant completedAt
    ) {
        static TradeSummaryDto from(TradeEntity t) {
            return new TradeSummaryDto(
                    t.getId(), t.getSlotNumber(), t.getEnvironment(), t.getSymbol(), t.getStatus(),
                    t.getCurrentLevelReached(), t.getTotalBuyQuoteCost(), t.getTotalBaseAcquired(),
                    t.getWeightedAvgBuyPrice(), t.getTotalSellQuoteProceeds(), t.getTotalFeesUsdt(),
                    t.getGrossPnlUsdt(), t.getNetPnlUsdt(), t.getExitReason(),
                    t.getStartedAt(), t.getCompletedAt()
            );
        }
    }

    public record TradeDetailDto(
            TradeSummaryDto summary,
            List<OrderIntentEntity> orderIntents,
            List<ExchangeOrderEntity> exchangeOrders,
            List<FillEntity> fills
    ) {}

    public record PnlAnalyticsDto(
            String environment,
            int completedTradesCount,
            int winsCount,
            int lossesCount,
            BigDecimal realizedNetPnlUsdt,
            BigDecimal activeUnrealizedPnlUsdt,
            BigDecimal totalRealizedFeesUsdt
    ) {}
}
