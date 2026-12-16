package com.tradebotai.api;

import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.execution.ManualExitService;
import com.tradebotai.slot.SlotCapitalManager;
import com.tradebotai.strategy.BotControlService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST endpoints for Bot ON/OFF control and the 3 independent Active Trading Slot cards.
 */
@RestController
@RequestMapping("/api/v1")
public class BotAndSlotsController {

    private final BotControlService botControlService;
    private final SlotCapitalManager slotCapitalManager;
    private final ManualExitService manualExitService;

    public BotAndSlotsController(
            BotControlService botControlService,
            SlotCapitalManager slotCapitalManager,
            ManualExitService manualExitService
    ) {
        this.botControlService = botControlService;
        this.slotCapitalManager = slotCapitalManager;
        this.manualExitService = manualExitService;
    }

    @GetMapping("/bot")
    public BotControlService.BotStateDto getBotState() {
        return botControlService.getBotState();
    }

    @PostMapping("/bot/on")
    public BotControlService.BotStateDto turnBotOn(Authentication authentication) {
        String actor = authentication != null ? authentication.getName() : "USER";
        return botControlService.turnBotOn(actor);
    }

    @PostMapping("/bot/off")
    public BotControlService.BotStateDto turnBotOff(Authentication authentication) {
        String actor = authentication != null ? authentication.getName() : "USER";
        return botControlService.turnBotOff(actor);
    }

    @PostMapping("/bot/environment/{environment}")
    public BotControlService.BotStateDto switchEnvironment(
            @PathVariable TradingEnvironment environment,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : "USER";
        return botControlService.switchEnvironment(environment, actor);
    }

    @GetMapping("/slots/{environment}")
    public List<SlotCapitalManager.SlotCardDto> listSlots(@PathVariable TradingEnvironment environment) {
        return slotCapitalManager.listSlotCards(environment);
    }

    @PostMapping("/slots/{slotNumber}/manual-exit")
    public ManualExitService.ManualExitResult manualExit(
            @PathVariable short slotNumber,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : "USER";
        return manualExitService.requestManualExit(slotNumber, actor, null);
    }
}
