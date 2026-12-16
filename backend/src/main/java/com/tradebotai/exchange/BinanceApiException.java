package com.tradebotai.exchange;

public class BinanceApiException extends RuntimeException {

    public enum ErrorCategory {
        PERMANENT_AUTH,
        PERMISSION_DENIED,
        CLOCK_DRIFT,
        RATE_LIMIT,
        TIMEOUT_UNCERTAIN,
        EXCHANGE_REJECTED,
        TRANSIENT_SERVER
    }

    private final ErrorCategory category;
    private final int httpStatus;
    private final int binanceCode;
    private final Long retryAfterSeconds;

    public BinanceApiException(
            ErrorCategory category,
            int httpStatus,
            int binanceCode,
            String message,
            Long retryAfterSeconds
    ) {
        super(message);
        this.category = category;
        this.httpStatus = httpStatus;
        this.binanceCode = binanceCode;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public BinanceApiException(
            ErrorCategory category,
            int httpStatus,
            int binanceCode,
            String message,
            Throwable cause
    ) {
        super(message, cause);
        this.category = category;
        this.httpStatus = httpStatus;
        this.binanceCode = binanceCode;
        this.retryAfterSeconds = null;
    }

    public ErrorCategory getCategory() { return category; }
    public int getHttpStatus() { return httpStatus; }
    public int getBinanceCode() { return binanceCode; }
    public Long getRetryAfterSeconds() { return retryAfterSeconds; }

    public boolean isPermanent() {
        return category == ErrorCategory.PERMANENT_AUTH
                || category == ErrorCategory.PERMISSION_DENIED
                || category == ErrorCategory.EXCHANGE_REJECTED;
    }
}
