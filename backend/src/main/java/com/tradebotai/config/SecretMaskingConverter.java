package com.tradebotai.config;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

import java.util.regex.Pattern;

/**
 * Scrubs API keys, secrets, signatures, and private key PEM blocks from log lines.
 */
public class SecretMaskingConverter extends MessageConverter {

    private static final Pattern PEM_PATTERN = Pattern.compile(
            "-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z0-9 ]*PRIVATE KEY-----",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern QUERY_SECRET_PATTERN = Pattern.compile(
            "(?i)(signature|apiSecret|secretKey|secretMaterial|privateKey|apiKey|password)=([^&\\s,;]+)"
    );
    private static final Pattern HEADER_KEY_PATTERN = Pattern.compile(
            "(?i)(X-MBX-APIKEY|Authorization)\\s*[:=]\\s*([^\\s,;]+)"
    );
    private static final Pattern JSON_SECRET_PATTERN = Pattern.compile(
            "(?i)\"(secretKey|secretMaterial|privateKey|apiKey|password|signature)\"\\s*:\\s*\"([^\"]+)\""
    );

    @Override
    public String convert(ILoggingEvent event) {
        return mask(super.convert(event));
    }

    public static String mask(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        String sanitized = PEM_PATTERN.matcher(input).replaceAll("[REDACTED_PRIVATE_KEY]");
        sanitized = QUERY_SECRET_PATTERN.matcher(sanitized).replaceAll("$1=[REDACTED]");
        sanitized = HEADER_KEY_PATTERN.matcher(sanitized).replaceAll("$1=[REDACTED]");
        sanitized = JSON_SECRET_PATTERN.matcher(sanitized).replaceAll("\"$1\":\"[REDACTED]\"");
        return sanitized;
    }
}
