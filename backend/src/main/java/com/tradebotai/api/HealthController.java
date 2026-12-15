package com.tradebotai.api;

import com.tradebotai.monitoring.SystemHealthService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/health")
public class HealthController {

    private final SystemHealthService systemHealthService;
    private final JdbcTemplate jdbcTemplate;

    public HealthController(SystemHealthService systemHealthService, JdbcTemplate jdbcTemplate) {
        this.systemHealthService = systemHealthService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/public")
    public Map<String, Object> publicHealth() {
        boolean dbReachable = false;
        try {
            dbReachable = Integer.valueOf(1).equals(jdbcTemplate.queryForObject("SELECT 1", Integer.class));
        } catch (Exception ignored) {
            // Do not expose internal DB stack traces on unauthenticated endpoint
        }
        return Map.of(
                "status", dbReachable ? "UP" : "DEGRADED",
                "service", "tradebot-ai",
                "timestamp", Instant.now().toString()
        );
    }

    @GetMapping("/system")
    public SystemHealthService.SystemHealthSnapshot systemHealth() {
        return systemHealthService.captureSystemHealth();
    }
}
