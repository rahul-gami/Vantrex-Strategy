package com.tradebotai.api;

import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.monitoring.SystemHealthService;
import com.tradebotai.slot.SlotCapitalManager;
import com.tradebotai.strategy.BotControlService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Section 13.1 & 16: Real-time Server-Sent Events stream for live dashboard status,
 * slots, and system health updates, with sequence IDs and clean disconnect handling.
 */
@RestController
@RequestMapping("/api/v1/stream")
public class DashboardStreamController {

    private final BotControlService botControlService;
    private final SystemHealthService systemHealthService;
    private final SlotCapitalManager slotCapitalManager;
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);
    private final AtomicLong sequence = new AtomicLong(0);

    public DashboardStreamController(
            BotControlService botControlService,
            SystemHealthService systemHealthService,
            SlotCapitalManager slotCapitalManager
    ) {
        this.botControlService = botControlService;
        this.systemHealthService = systemHealthService;
        this.slotCapitalManager = slotCapitalManager;
    }

    @GetMapping(value = "/dashboard", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamDashboard() {
        SseEmitter emitter = new SseEmitter(0L);
        ScheduledFuture<?> task = scheduler.scheduleAtFixedRate(() -> {
            try {
                BotControlService.BotStateDto bot = botControlService.getBotState();
                TradingEnvironment env = TradingEnvironment.valueOf(bot.activeEnvironment());
                Map<String, Object> payload = Map.of(
                        "seq", sequence.incrementAndGet(),
                        "timestamp", Instant.now().toString(),
                        "botState", bot,
                        "health", systemHealthService.captureSystemHealth(),
                        "slots", slotCapitalManager.listSlotCards(env)
                );
                emitter.send(SseEmitter.event()
                        .id(String.valueOf(sequence.get()))
                        .name("dashboard-tick")
                        .data(payload));
            } catch (IOException | IllegalStateException ex) {
                emitter.complete();
            } catch (Exception ex) {
                // Keep stream alive across transient tick errors
            }
        }, 0, 3, TimeUnit.SECONDS);

        emitter.onCompletion(() -> task.cancel(true));
        emitter.onTimeout(() -> {
            task.cancel(true);
            emitter.complete();
        });
        emitter.onError((err) -> task.cancel(true));
        return emitter;
    }
}
