package com.tradebotai.strategy;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FourLevelStrategyEngineTest {

    private final FourLevelStrategyEngine engine = new FourLevelStrategyEngine();

    @Test
    void calculatesExact1x3x9x27BreakdownAnd3xFeeReserve() {
        FourLevelStrategyEngine.LevelBreakdown breakdown =
                engine.calculateBreakdown(new BigDecimal("100"), new BigDecimal("0.001"));

        assertThat(breakdown.level1Usdt()).isEqualByComparingTo("100");
        assertThat(breakdown.level2Usdt()).isEqualByComparingTo("300");
        assertThat(breakdown.level3Usdt()).isEqualByComparingTo("900");
        assertThat(breakdown.level4Usdt()).isEqualByComparingTo("2700");
        assertThat(breakdown.totalPrincipalUsdt()).isEqualByComparingTo("4000");
        assertThat(breakdown.estimatedCycleFeesUsdt()).isEqualByComparingTo("8.00");
        assertThat(breakdown.feeReserve3xUsdt()).isEqualByComparingTo("24.00");
        assertThat(breakdown.totalRequiredReservationUsdt()).isEqualByComparingTo("4024.00");
    }

    @Test
    void usesActualGapFillPriceAsNextTriggerBasis() {
        // Level 1 fills at 100 -> Level 2 trigger = 95
        BigDecimal l2Trigger = engine.nextBuyTriggerPrice(new BigDecimal("100"));
        assertThat(l2Trigger).isEqualByComparingTo("95");

        // Market gaps down to 92 -> Level 2 triggers and actually fills at 92
        FourLevelStrategyEngine.TradeSnapshot afterL1 = new FourLevelStrategyEngine.TradeSnapshot(
                1, new BigDecimal("100"), new BigDecimal("100"), new BigDecimal("1")
        );
        FourLevelStrategyEngine.StrategyDecision d2 = engine.evaluateActiveTrade(afterL1, new BigDecimal("92"));
        assertThat(d2.action()).isEqualTo(FourLevelStrategyEngine.DecisionAction.TRIGGER_BUY_LEVEL);
        assertThat(d2.targetLevel()).isEqualTo(2);

        // Next trigger MUST be 92 * 0.95 = 87.40 (NOT 95 * 0.95 = 90.25)
        BigDecimal l3Trigger = engine.nextBuyTriggerPrice(new BigDecimal("92"));
        assertThat(l3Trigger).isEqualByComparingTo("87.40");

        // At 89.00 (below 90.25 theoretical, above 87.40 actual), must HOLD
        FourLevelStrategyEngine.TradeSnapshot afterL2 = new FourLevelStrategyEngine.TradeSnapshot(
                2, new BigDecimal("92"), new BigDecimal("400"), new BigDecimal("4.260869565217391304")
        );
        assertThat(engine.evaluateActiveTrade(afterL2, new BigDecimal("89.00")).action())
                .isEqualTo(FourLevelStrategyEngine.DecisionAction.HOLD);

        // At 87.40, Level 3 triggers
        FourLevelStrategyEngine.StrategyDecision d3 = engine.evaluateActiveTrade(afterL2, new BigDecimal("87.40"));
        assertThat(d3.action()).isEqualTo(FourLevelStrategyEngine.DecisionAction.TRIGGER_BUY_LEVEL);
        assertThat(d3.targetLevel()).isEqualTo(3);
    }

    @Test
    void triggersProfitExitAt5PctAboveWeightedAverageAtAnyLevel() {
        // L1 = 100 USDT @ 100 (1 coin), L2 = 300 USDT @ 90 (3.333333... coins) -> total 400 USDT / 4.333333333333333333 coins
        BigDecimal qty = new BigDecimal("1").add(new BigDecimal("300").divide(new BigDecimal("90"), 18, java.math.RoundingMode.HALF_UP));
        BigDecimal avg = engine.weightedAverageBuyPrice(new BigDecimal("400"), qty);
        BigDecimal profitTrigger = engine.profitExitTriggerPrice(avg);

        FourLevelStrategyEngine.TradeSnapshot trade = new FourLevelStrategyEngine.TradeSnapshot(
                2, new BigDecimal("90"), new BigDecimal("400"), qty
        );

        assertThat(engine.evaluateActiveTrade(trade, profitTrigger.subtract(new BigDecimal("0.01"))).action())
                .isEqualTo(FourLevelStrategyEngine.DecisionAction.HOLD);
        assertThat(engine.evaluateActiveTrade(trade, profitTrigger).action())
                .isEqualTo(FourLevelStrategyEngine.DecisionAction.TRIGGER_PROFIT_EXIT);
    }

    @Test
    void triggersEmergencyExitOnlyAfterLevel4AndRejectsLevel5() {
        FourLevelStrategyEngine.TradeSnapshot afterL4 = new FourLevelStrategyEngine.TradeSnapshot(
                4, new BigDecimal("80"), new BigDecimal("4000"), new BigDecimal("45")
        );
        // 80 * 0.95 = 76.00
        assertThat(engine.evaluateActiveTrade(afterL4, new BigDecimal("76.01")).action())
                .isEqualTo(FourLevelStrategyEngine.DecisionAction.HOLD);
        assertThat(engine.evaluateActiveTrade(afterL4, new BigDecimal("76.00")).action())
                .isEqualTo(FourLevelStrategyEngine.DecisionAction.TRIGGER_EMERGENCY_EXIT);

        assertThatThrownBy(() -> engine.buyAmountForLevel(new BigDecimal("100"), 5))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
