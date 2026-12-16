package com.tradebotai.scanner;

import com.tradebotai.exchange.BinanceDtos;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class ExchangeFilterValidatorTest {

    private final ExchangeFilterValidator validator = new ExchangeFilterValidator();

    @Test
    void passesWhenAllFourLevelsSatisfyExchangeFilters() {
        BinanceDtos.ExchangeSymbolInfo sym = symbol("ETHUSDT", "TRADING", true, "5.00", "9000000", "0.001", "1000", "0.001");

        ExchangeFilterValidator.ValidationResult res = validator.validateAllFourLevels(
                sym, new BigDecimal("100"), new BigDecimal("2500")
        );
        assertThat(res.passed()).isTrue();
    }

    @Test
    void rejectsWhenLevel1IsBelowMinNotionalWithoutReducingStrategy() {
        BinanceDtos.ExchangeSymbolInfo sym = symbol("BTCUSDT", "TRADING", true, "15.00", "9000000", "0.0001", "1000", "0.0001");

        ExchangeFilterValidator.ValidationResult res = validator.validateAllFourLevels(
                sym, new BigDecimal("10"), new BigDecimal("50000")
        );
        assertThat(res.passed()).isFalse();
        assertThat(res.failureReason()).contains("Level 1").contains("minNotional");
    }

    @Test
    void rejectsWhenLevel4ExceedsMaxNotionalOrMaxQtyEvenIfLevel1Passes() {
        BinanceDtos.ExchangeSymbolInfo sym = symbol("SMALLUSDT", "TRADING", true, "5.00", "2000.00", "0.01", "100000", "0.01");

        // Level 1 = 100 (ok), Level 2 = 300 (ok), Level 3 = 900 (ok), Level 4 = 2700 (> maxNotional 2000)
        ExchangeFilterValidator.ValidationResult res = validator.validateAllFourLevels(
                sym, new BigDecimal("100"), new BigDecimal("1.00")
        );
        assertThat(res.passed()).isFalse();
        assertThat(res.failureReason()).contains("Level 4").contains("maxNotional");
    }

    @Test
    void rejectsHaltedOrNonSpotSymbols() {
        BinanceDtos.ExchangeSymbolInfo halted = symbol("HALTUSDT", "BREAK", true, "5.00", "9000000", "0.01", "100000", "0.01");
        assertThat(validator.validateAllFourLevels(halted, new BigDecimal("100"), new BigDecimal("10")).passed()).isFalse();
    }

    private static BinanceDtos.ExchangeSymbolInfo symbol(
            String symbol,
            String status,
            boolean spotAllowed,
            String minNotional,
            String maxNotional,
            String minQty,
            String maxQty,
            String stepSize
    ) {
        return new BinanceDtos.ExchangeSymbolInfo(
                symbol, status, symbol.replace("USDT", ""), "USDT", spotAllowed,
                new BigDecimal("0.0001"), new BigDecimal("1000000"), new BigDecimal("0.0001"),
                new BigDecimal(minQty), new BigDecimal(maxQty), new BigDecimal(stepSize),
                new BigDecimal(minQty), new BigDecimal(maxQty), new BigDecimal(stepSize),
                new BigDecimal(minNotional), new BigDecimal(maxNotional)
        );
    }
}
