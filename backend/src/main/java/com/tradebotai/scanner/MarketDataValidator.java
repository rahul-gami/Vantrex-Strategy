package com.tradebotai.scanner;

import com.tradebotai.exchange.BinanceDtos;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Section 4.6: Rejects stale, missing, malformed, or inconsistent market data
 * before ranking or new entry decisions.
 */
@Component
public class MarketDataValidator {

    public ValidationResult validate(
            BinanceDtos.Ticker24h ticker,
            BinanceDtos.BookTicker book,
            long staleThresholdMs,
            Instant now
    ) {
        if (ticker == null) {
            return ValidationResult.fail("Missing 24h ticker snapshot.");
        }
        if (ticker.lastPrice() == null || ticker.lastPrice().compareTo(BigDecimal.ZERO) <= 0) {
            return ValidationResult.fail("Last price is missing or non-positive.");
        }
        if (ticker.priceChangePercent() == null) {
            return ValidationResult.fail("24h price change percentage is missing.");
        }
        if (ticker.quoteVolume() == null || ticker.quoteVolume().compareTo(BigDecimal.ZERO) < 0) {
            return ValidationResult.fail("24h quote volume is invalid.");
        }
        if (ticker.closeTimeMs() > 0 && staleThresholdMs > 0) {
            long ageMs = now.toEpochMilli() - ticker.closeTimeMs();
            if (ageMs > staleThresholdMs) {
                return ValidationResult.fail("Market ticker is stale (" + ageMs + " ms old).");
            }
        }
        if (book == null || book.bidPrice() == null || book.askPrice() == null) {
            return ValidationResult.fail("Best bid/ask book ticker is missing.");
        }
        if (book.bidPrice().compareTo(BigDecimal.ZERO) <= 0 || book.askPrice().compareTo(BigDecimal.ZERO) <= 0) {
            return ValidationResult.fail("Bid/ask prices must be positive.");
        }
        if (book.bidPrice().compareTo(book.askPrice()) > 0) {
            return ValidationResult.fail("Crossed/malformed book: bid exceeds ask.");
        }
        return ValidationResult.ok();
    }

    public record ValidationResult(boolean valid, String reason) {
        public static ValidationResult ok() {
            return new ValidationResult(true, null);
        }

        public static ValidationResult fail(String reason) {
            return new ValidationResult(false, reason);
        }
    }
}
