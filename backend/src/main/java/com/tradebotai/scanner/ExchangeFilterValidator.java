package com.tradebotai.scanner;

import com.tradebotai.exchange.BinanceDtos;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Section 4.4: Validates that ALL FOUR planned buy levels (1X, 3X, 9X, 27X)
 * satisfy current Binance symbol filters using exact decimal arithmetic.
 * Never silently reduces level amounts or alters the 1x/3x/9x/27x strategy.
 */
@Component
public class ExchangeFilterValidator {

    private static final List<Integer> LEVEL_MULTIPLIERS = List.of(1, 3, 9, 27);
    private static final BigDecimal DROP_FACTOR = new BigDecimal("0.95");

    public ValidationResult validateAllFourLevels(
            BinanceDtos.ExchangeSymbolInfo symbolInfo,
            BigDecimal level1AmountUsdt,
            BigDecimal currentPrice
    ) {
        if (symbolInfo == null) {
            return ValidationResult.fail("Symbol missing from Exchange Information.");
        }
        if (!"TRADING".equalsIgnoreCase(symbolInfo.status())) {
            return ValidationResult.fail("Symbol status is " + symbolInfo.status() + " (must be TRADING).");
        }
        if (!symbolInfo.spotTradingAllowed()) {
            return ValidationResult.fail("Spot trading is disabled for symbol.");
        }
        if (!"USDT".equalsIgnoreCase(symbolInfo.quoteAsset())) {
            return ValidationResult.fail("Quote asset is " + symbolInfo.quoteAsset() + " (USDT-only required).");
        }
        if (currentPrice == null || currentPrice.compareTo(BigDecimal.ZERO) <= 0) {
            return ValidationResult.fail("Current price must be positive.");
        }
        if (level1AmountUsdt == null || level1AmountUsdt.compareTo(BigDecimal.ZERO) <= 0) {
            return ValidationResult.fail("Level 1 amount X must be positive.");
        }

        BigDecimal projectedPrice = currentPrice;
        for (int i = 0; i < LEVEL_MULTIPLIERS.size(); i++) {
            int levelNum = i + 1;
            BigDecimal levelUsdt = level1AmountUsdt.multiply(BigDecimal.valueOf(LEVEL_MULTIPLIERS.get(i)));

            if (symbolInfo.minNotional().compareTo(BigDecimal.ZERO) > 0
                    && levelUsdt.compareTo(symbolInfo.minNotional()) < 0) {
                return ValidationResult.fail(
                        "Level " + levelNum + " (" + levelUsdt.toPlainString()
                                + " USDT) is below minNotional " + symbolInfo.minNotional().toPlainString()
                );
            }
            if (symbolInfo.maxNotional().compareTo(BigDecimal.ZERO) > 0
                    && levelUsdt.compareTo(symbolInfo.maxNotional()) > 0) {
                return ValidationResult.fail(
                        "Level " + levelNum + " (" + levelUsdt.toPlainString()
                                + " USDT) exceeds maxNotional " + symbolInfo.maxNotional().toPlainString()
                );
            }

            if (symbolInfo.minPrice().compareTo(BigDecimal.ZERO) > 0
                    && projectedPrice.compareTo(symbolInfo.minPrice()) < 0) {
                return ValidationResult.fail(
                        "Level " + levelNum + " projected price " + projectedPrice.toPlainString()
                                + " is below minPrice " + symbolInfo.minPrice().toPlainString()
                );
            }
            if (symbolInfo.maxPrice().compareTo(BigDecimal.ZERO) > 0
                    && projectedPrice.compareTo(symbolInfo.maxPrice()) > 0) {
                return ValidationResult.fail(
                        "Level " + levelNum + " projected price " + projectedPrice.toPlainString()
                                + " exceeds maxPrice " + symbolInfo.maxPrice().toPlainString()
                );
            }

            BigDecimal rawQty = levelUsdt.divide(projectedPrice, 18, RoundingMode.DOWN);
            BigDecimal step = symbolInfo.marketStepSize().compareTo(BigDecimal.ZERO) > 0
                    ? symbolInfo.marketStepSize()
                    : symbolInfo.stepSize();
            BigDecimal effectiveQty = floorToStep(rawQty, step);

            BigDecimal minQty = symbolInfo.marketMinQty().compareTo(BigDecimal.ZERO) > 0
                    ? symbolInfo.marketMinQty()
                    : symbolInfo.minQty();
            BigDecimal maxQty = symbolInfo.marketMaxQty().compareTo(BigDecimal.ZERO) > 0
                    ? symbolInfo.marketMaxQty()
                    : symbolInfo.maxQty();

            if (effectiveQty.compareTo(BigDecimal.ZERO) <= 0
                    || (minQty.compareTo(BigDecimal.ZERO) > 0 && effectiveQty.compareTo(minQty) < 0)) {
                return ValidationResult.fail(
                        "Level " + levelNum + " rounded qty " + effectiveQty.toPlainString()
                                + " is below minQty " + minQty.toPlainString()
                );
            }
            if (maxQty.compareTo(BigDecimal.ZERO) > 0 && effectiveQty.compareTo(maxQty) > 0) {
                return ValidationResult.fail(
                        "Level " + levelNum + " rounded qty " + effectiveQty.toPlainString()
                                + " exceeds maxQty " + maxQty.toPlainString()
                );
            }

            // Verify post-rounding notional still satisfies minNotional
            BigDecimal effectiveNotional = effectiveQty.multiply(projectedPrice);
            if (symbolInfo.minNotional().compareTo(BigDecimal.ZERO) > 0
                    && effectiveNotional.compareTo(symbolInfo.minNotional()) < 0) {
                return ValidationResult.fail(
                        "Level " + levelNum + " post-step notional " + effectiveNotional.toPlainString()
                                + " is below minNotional " + symbolInfo.minNotional().toPlainString()
                );
            }

            projectedPrice = projectedPrice.multiply(DROP_FACTOR);
        }

        return ValidationResult.ok();
    }

    public static BigDecimal floorToStep(BigDecimal value, BigDecimal step) {
        if (step == null || step.compareTo(BigDecimal.ZERO) <= 0) {
            return value;
        }
        BigDecimal steps = value.divide(step, 0, RoundingMode.DOWN);
        return steps.multiply(step);
    }

    public record ValidationResult(boolean passed, String failureReason) {
        public static ValidationResult ok() {
            return new ValidationResult(true, null);
        }

        public static ValidationResult fail(String reason) {
            return new ValidationResult(false, reason);
        }
    }
}
