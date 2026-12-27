package com.splitgrid.reliability;

import com.splitgrid.auth.ActorPrincipal;
import com.splitgrid.auth.Role;
import com.splitgrid.command.CommandMetrics;
import com.splitgrid.contract.ContractService;
import java.time.Clock;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("!migrate & !seed")
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final EndpointProbeService probeService;
    private final CommandMetrics commandMetrics;
    private final ReconciliationService reconciliationService;
    private final Clock clock;

    public AdminController(
        EndpointProbeService probeService,
        CommandMetrics commandMetrics,
        ReconciliationService reconciliationService,
        Clock clock
    ) {
        this.probeService = probeService;
        this.commandMetrics = commandMetrics;
        this.reconciliationService = reconciliationService;
        this.clock = clock;
    }

    @GetMapping("/metrics")
    public ReliabilityDtos.MetricsResponse metrics(@AuthenticationPrincipal ActorPrincipal actor) {
        ContractService.requireRole(actor, Role.ADMIN);
        return new ReliabilityDtos.MetricsResponse(
            clock.instant(),
            probeService.probeAll(),
            commandMetrics.retries(),
            commandMetrics.replays(),
            commandMetrics.unknownOutcomes()
        );
    }

    @GetMapping("/reconciliation")
    public ReliabilityDtos.ReconciliationReport reconciliation(@AuthenticationPrincipal ActorPrincipal actor) {
        ContractService.requireRole(actor, Role.ADMIN);
        return reconciliationService.runAndPersist();
    }
}
