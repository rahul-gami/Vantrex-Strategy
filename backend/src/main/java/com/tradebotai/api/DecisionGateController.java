package com.tradebotai.api;

import com.tradebotai.monitoring.AuditEventService;
import com.tradebotai.persistence.entity.OwnerDecisionGateEntity;
import com.tradebotai.persistence.repo.OwnerDecisionGateRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Section 20: Exposes all owner decision gates that block Live trading until explicitly confirmed.
 */
@RestController
@RequestMapping("/api/v1/decision-gates")
public class DecisionGateController {

    private final OwnerDecisionGateRepository gateRepository;
    private final AuditEventService auditEventService;

    public DecisionGateController(
            OwnerDecisionGateRepository gateRepository,
            AuditEventService auditEventService
    ) {
        this.gateRepository = gateRepository;
        this.auditEventService = auditEventService;
    }

    @GetMapping
    public List<OwnerDecisionGateEntity> listAll() {
        return gateRepository.findAllByOrderByCategoryAscDecisionKeyAsc();
    }

    @PutMapping("/{decisionKey}")
    public OwnerDecisionGateEntity updateGate(
            @PathVariable String decisionKey,
            @Valid @RequestBody UpdateGateRequest request,
            Authentication authentication
    ) {
        OwnerDecisionGateEntity gate = gateRepository.findById(decisionKey)
                .orElseThrow(() -> new IllegalArgumentException("Unknown decision gate: " + decisionKey));

        String actor = authentication != null ? authentication.getName() : "OWNER";
        String prevStatus = gate.getGateStatus();
        gate.setGateStatus(request.gateStatus());
        if (request.configuredValueJson() != null && !request.configuredValueJson().isBlank()) {
            gate.setConfiguredValueJson(request.configuredValueJson());
        }
        gate.setConfirmedBy(actor);
        gate.setConfirmedAt(Instant.now());
        gate.setUpdatedAt(Instant.now());
        OwnerDecisionGateEntity saved = gateRepository.save(gate);

        auditEventService.record(
                "OWNER_DECISION_GATE_UPDATED",
                "SYSTEM",
                null,
                null,
                null,
                UUID.randomUUID(),
                actor,
                prevStatus,
                saved.getGateStatus(),
                "Decision gate " + decisionKey + " updated to " + saved.getGateStatus(),
                saved.getConfiguredValueJson()
        );
        return saved;
    }

    public record UpdateGateRequest(
            @NotBlank String gateStatus,
            String configuredValueJson
    ) {}
}
