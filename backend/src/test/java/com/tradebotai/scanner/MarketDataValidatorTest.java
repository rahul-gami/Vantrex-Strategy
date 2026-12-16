package com.tradebotai.scanner;

import com.tradebotai.exchange.BinanceDtos;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class MarketDataValidatorTest {

    private final MarketDataValidator validator = new MarketDataValidator();

    @Test
    void acceptsFreshConsistentMarketData() {
        Instant now = Instant.now();
        BinanceDtos.Ticker24h ticker = new BinanceDtos.Ticker24h(
                "BTCUSDT", new BigDecimal("50000"), new BigDecimal("-5.2"),
                new BigDecimal("53000"), new BigDecimal("49000"), new BigDecimal("25000000"),
                now.minusMillis(1000).toEpochMilli()
        );
        BinanceDtos.BookTicker book = new BinanceDtos.BookTicker(
                "BTCUSDT", new BigDecimal("49995"), new BigDecimal("2"),
                new BigDecimal("50005"), new BigDecimal("2")
        );

        assertThat(validator.validate(ticker, book, 15000L, now).valid()).isTrue();
    }

    @Test
    void rejectsStaleTickerAndCrossedBook() {
        Instant now = Instant.now();
        BinanceDtos.Ticker24h staleTicker = new BinanceDtos.Ticker24h(
                "BTCUSDT", new BigDecimal("50000"), new BigDecimal("-5.2"),
                new BigDecimal("53000"), new BigDecimal("49000"), new BigDecimal("25000000"),
                now.minusMillis(30000).toEpochMilli()
        );
        BinanceDtos.BookTicker book = new BinanceDtos.BookTicker(
                "BTCUSDT", new BigDecimal("49995"), new BigDecimal("2"),
                new BigDecimal("50005"), new BigDecimal("2")
        );
        assertThat(validator.validate(staleTicker, book, 15000L, now).valid()).isFalse();

        BinanceDtos.Ticker24h freshTicker = new BinanceDtos.Ticker24h(
                "BTCUSDT", new BigDecimal("50000"), new BigDecimal("-5.2"),
                new BigDecimal("53000"), new BigDecimal("49000"), new BigDecimal("25000000"),
                now.minusMillis(500).toEpochMilli()
        );
        BinanceDtos.BookTicker crossed = new BinanceDtos.BookTicker(
                "BTCUSDT", new BigDecimal("50010"), new BigDecimal("2"),
                new BigDecimal("50005"), new BigDecimal("2")
        );
        assertThat(validator.validate(freshTicker, crossed, 15000L, now).valid()).isFalse();
    }
}
