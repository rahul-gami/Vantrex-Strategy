package com.tradebotai.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lightweight per-client sliding-window rate limiter protecting auth and mutating API routes.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final int AUTH_MAX_REQUESTS_PER_MINUTE = 20;
    private static final int MUTATING_MAX_REQUESTS_PER_MINUTE = 120;
    private static final int MAX_TRACKED_BUCKETS = 5000;

    private final Map<String, WindowBucket> buckets = new ConcurrentHashMap<>();

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String path = request.getRequestURI();
        String method = request.getMethod();

        boolean isAuthLogin = "/api/v1/auth/login".equals(path) && "POST".equalsIgnoreCase(method);
        boolean isMutatingApi = path.startsWith("/api/v1/")
                && !("GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method) || "OPTIONS".equalsIgnoreCase(method));

        if (!isAuthLogin && !isMutatingApi) {
            filterChain.doFilter(request, response);
            return;
        }

        if (buckets.size() > MAX_TRACKED_BUCKETS) {
            long nowEpochMinute = Instant.now().getEpochSecond() / 60;
            buckets.entrySet().removeIf(entry -> entry.getValue().epochMinute < nowEpochMinute - 1);
        }

        String clientIp = request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
        String bucketGroup = isAuthLogin ? "AUTH" : "API_WRITE";
        int limit = isAuthLogin ? AUTH_MAX_REQUESTS_PER_MINUTE : MUTATING_MAX_REQUESTS_PER_MINUTE;
        long currentMinute = Instant.now().getEpochSecond() / 60;
        String key = bucketGroup + ":" + clientIp;

        WindowBucket bucket = buckets.compute(key, (k, existing) -> {
            if (existing == null || existing.epochMinute != currentMinute) {
                return new WindowBucket(currentMinute);
            }
            return existing;
        });

        if (bucket.count.incrementAndGet() > limit) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write(
                    "{\"code\":\"RATE_LIMIT_EXCEEDED\",\"message\":\"Too many requests. Please wait and try again.\"}"
            );
            return;
        }

        filterChain.doFilter(request, response);
    }

    private static final class WindowBucket {
        final long epochMinute;
        final AtomicInteger count = new AtomicInteger(0);

        WindowBucket(long epochMinute) {
            this.epochMinute = epochMinute;
        }
    }
}
