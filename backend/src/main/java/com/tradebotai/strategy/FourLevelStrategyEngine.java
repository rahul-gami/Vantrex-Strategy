package com.tradebotai.strategy;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Pure, deterministic implementation of Section 7: Core Four-Level Averaging Strategy.
 * Independent of Binance SDK, database, and UI.
 *
 * Rules (NON-NEGOTIABLE):
 * - Buy amounts: 1X, 3X, 9X, 27X (total 40X principal per slot)
 * - Next buy trigger: P * 0.95 where P is the previous level's ACTUAL filled execution price
 * - Profit Exit: +5% above actual weighted average buy price at any level (1..4)
 * - Emergency Exit: ONLY after Level 4, at or below 95% of Level 4's actual filled buy price
 * - No Level 5 exists
 */
@Component
public class FourLevelStrategyEngine {

    public static final List<Integer> MULTIPLIERS = List.of(1, 3, 9, 27);
    public static final int TOTAL_PRINCIPAL_MULTIPLIER = 40;
    public static final BigDecimal BUY_DROP_FACTOR = new BigDecimal("0.95");
    public static final BigDecimal PROFIT_EXIT_FACTOR = new BigDecimal("1.05");
    public static final BigDecimal EMERGENCY_EXIT_FACTOR = new BigDecimal("0.95");
    public static final BigDecimal DEFAULT_SPOT_FEE_RATE = new BigDecimal("0.001"); // 0.10% Binance standard Spot fee
    public static final BigDecimal FEE_RESERVE_MULTIPLIER = new BigDecimal("3");

    public LevelBreakdown calculateBreakdown(BigDecimal level1AmountUsdt, BigDecimal feeRate) {
        if (level1AmountUsdt == null || level1AmountUsdt.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Level 1 amount X must be positive.");
        }
        BigDecimal effectiveFeeRate = (feeRate != null && feeRate.compareTo(BigDecimal.ZERO) >= 0)
                ? feeRate
                : DEFAULT_SPOT_FEE_RATE;

        BigDecimal l1 = level1AmountUsdt;
        BigDecimal l2 = level1AmountUsdt.multiply(BigDecimal.valueOf(3));
        BigDecimal l3 = level1AmountUsdt.multiply(BigDecimal.valueOf(9));
        BigDecimal l4 = level1AmountUsdt.multiply(BigDecimal.valueOf(27));
        BigDecimal totalPrincipal = level1AmountUsdt.multiply(BigDecimal.valueOf(TOTAL_PRINCIPAL_MULTIPLIER));

        // 4 planned buys (40X) + eventual full sell (~40X) = 80X notional fee volume
        BigDecimal estimatedSingleCycleFees = totalPrincipal
                .multiply(BigDecimal.valueOf(2))
                .multiply(effectiveFeeRate)
                .setScale(8, RoundingMode.UP);
        BigDecimal feeReserve3x = estimatedSingleCycleFees
                .multiply(FEE_RESERVE_MULTIPLIER)
                .setScale(8, RoundingMode.UP);

        return new LevelBreakdown(l1, l2, l3, l4, totalPrincipal, estimatedSingleCycleFees, feeReserve3x,
                totalPrincipal.add(feeReserve3x));
    }

    public BigDecimal buyAmountForLevel(BigDecimal level1AmountUsdt, int level) {
        if (level < 1 || level > 4) {
            throw new IllegalArgumentException("Strategy only supports levels 1 through 4. Requested: " + level);
        }
        return level1AmountUsdt.multiply(BigDecimal.valueOf(MULTIPLIERS.get(level - 1)));
    }

    public BigDecimal nextBuyTriggerPrice(BigDecimal previousLevelActualFillPrice) {
        if (previousLevelActualFillPrice == null || previousLevelActualFillPrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Previous level actual fill price must be positive.");
        }
        return previousLevelActualFillPrice.multiply(BUY_DROP_FACTOR).setScale(18, RoundingMode.HALF_UP);
    }

    public BigDecimal weightedAverageBuyPrice(BigDecimal totalActualBuyQuoteCost, BigDecimal totalActualBaseAcquired) {
        if (totalActualBaseAcquired == null || totalActualBaseAcquired.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Total actual acquired base quantity must be positive.");
        }
        if (totalActualBuyQuoteCost == null || totalActualBuyQuoteCost.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Total actual buy cost must be positive.");
        }
        return totalActualBuyQuoteCost.divide(totalActualBaseAcquired, 18, RoundingMode.HALF_UP);
    }

    public BigDecimal profitExitTriggerPrice(BigDecimal weightedAverageBuyPrice) {
        if (weightedAverageBuyPrice == null || weightedAverageBuyPrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Weighted average buy price must be positive.");
        }
        return weightedAverageBuyPrice.multiply(PROFIT_EXIT_FACTOR).setScale(18, RoundingMode.HALF_UP);
    }

    public BigDecimal emergencyExitTriggerPrice(BigDecimal level4ActualFillPrice) {
        if (level4ActualFillPrice == null || level4ActualFillPrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Level 4 actual fill price must be positive.");
        }
        return level4ActualFillPrice.multiply(EMERGENCY_EXIT_FACTOR).setScale(18, RoundingMode.HALF_UP);
    }

    /**
     * Evaluates the deterministic strategy decision for an active trade given the current market price.
     * Profit Exit takes precedence if market price is >= +5% above weighted average.
     * Emergency Exit is ONLY evaluated when currentLevelReached == 4.
     * Next Buy is evaluated when currentLevelReached is 1, 2, or 3 and market price <= nextBuyTrigger.
     */
    public StrategyDecision evaluateActiveTrade(TradeSnapshot trade, BigDecimal currentMarketPrice) {
        if (currentMarketPrice == null || currentMarketPrice.compareTo(BigDecimal.ZERO) <= 0) {
            return new StrategyDecision(DecisionAction.HOLD, null, "Market price unavailable or non-positive.");
        }
        if (trade.currentLevelReached() < 1 || trade.currentLevelReached() > 4) {
            return new StrategyDecision(DecisionAction.HOLD, null, "No filled level yet.");
        }

        BigDecimal avgBuy = weightedAverageBuyPrice(trade.totalActualBuyQuoteCost(), trade.totalActualBaseAcquired());
        BigDecimal profitTrigger = profitExitTriggerPrice(avgBuy);
        if (currentMarketPrice.compareTo(profitTrigger) >= 0) {
            return new StrategyDecision(
                    DecisionAction.TRIGGER_PROFIT_EXIT,
                    null,
                    "Market price " + currentMarketPrice.toPlainString()
                            + " >= +5% profit exit trigger " + profitTrigger.toPlainString()
            );
        }

        if (trade.currentLevelReached() == 4) {
            BigDecimal l4Price = trade.lastCompletedLevelFillPrice();
            BigDecimal emergencyTrigger = emergencyExitTriggerPrice(l4Price);
            if (currentMarketPrice.compareTo(emergencyTrigger) <= 0) {
                return new StrategyDecision(
                        DecisionAction.TRIGGER_EMERGENCY_EXIT,
                        null,
                        "Market price " + currentMarketPrice.toPlainString()
                                + " <= post-Level-4 -5% emergency trigger " + emergencyTrigger.toPlainString()
                );
            }
            return new StrategyDecision(DecisionAction.HOLD, null, "Level 4 active; monitoring profit or emergency exit.");
        }

        // Levels 1, 2, or 3: evaluate next averaging buy level (2, 3, or 4)
        BigDecimal nextBuyTrigger = nextBuyTriggerPrice(trade.lastCompletedLevelFillPrice());
        if (currentMarketPrice.compareTo(nextBuyTrigger) <= 0) {
            int nextLevel = trade.currentLevelReached() + 1;
            return new StrategyDecision(
                    DecisionAction.TRIGGER_BUY_LEVEL,
                    nextLevel,
                    "Market price " + currentMarketPrice.toPlainString()
                            + " <= Level " + nextLevel + " trigger " + nextBuyTrigger.toPlainString()
            );
        }

        return new StrategyDecision(DecisionAction.HOLD, null, "Within hold band.");
    }

    public enum DecisionAction {
        HOLD,
        TRIGGER_BUY_LEVEL,
        TRIGGER_PROFIT_EXIT,
        TRIGGER_EMERGENCY_EXIT
    }

    public record TradeSnapshot(
            int currentLevelReached,
            BigDecimal lastCompletedLevelFillPrice,
            BigDecimal totalActualBuyQuoteCost,
            BigDecimal totalActualBaseAcquired
    ) {}

    public record StrategyDecision(
            DecisionAction action,
            Integer targetLevel,
            String reason
    ) {}

    public record LevelBreakdown(
            BigDecimal level1Usdt,
            BigDecimal level2Usdt,
            BigDecimal level3Usdt,
            BigDecimal level4Usdt,
            BigDecimal totalPrincipalUsdt,
            BigDecimal estimatedCycleFeesUsdt,
            BigDecimal feeReserve3xUsdt,
            BigDecimal totalRequiredReservationUsdt
    ) {}
}
