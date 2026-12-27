package com.splitgrid.command;

import com.splitgrid.auth.ActorPrincipal;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("!migrate & !seed")
@RequestMapping("/api/v1/operations")
public class OperationController {

    private final OperationService operationService;

    public OperationController(OperationService operationService) {
        this.operationService = operationService;
    }

    @GetMapping("/{id}")
    public OperationService.OperationResponse getOperation(
        @AuthenticationPrincipal ActorPrincipal actor,
        @PathVariable("id") UUID id
    ) {
        return operationService.findOwnCommitted(actor, id);
    }
}
