package com.splitgrid.dispute;

import com.splitgrid.auth.ActorPrincipal;
import com.splitgrid.common.PageResponse;
import com.splitgrid.common.ReceiptResponse;
import com.splitgrid.common.UuidUtils;
import com.splitgrid.contract.ContractController;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("!migrate & !seed")
@RequestMapping("/api/v1")
public class DisputeController {

    private final DisputeService service;

    public DisputeController(DisputeService service) {
        this.service = service;
    }

    @PostMapping("/milestones/{id}/dispute")
    public ResponseEntity<ReceiptResponse> open(
        @AuthenticationPrincipal ActorPrincipal actor,
        @PathVariable("id") UUID id,
        @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
        @Valid @RequestBody DisputeDtos.OpenDisputeRequest request
    ) {
        UUID opId = UuidUtils.requireUuidV4Header(idempotencyKey);
        return ContractController.toResponse(service.open(actor, id, opId, request));
    }

    @GetMapping("/disputes")
    public PageResponse<DisputeDtos.DisputeResponse> list(
        @AuthenticationPrincipal ActorPrincipal actor,
        @RequestParam(name = "status", required = false) String status,
        @RequestParam(name = "limit", required = false) Integer limit,
        @RequestParam(name = "cursor", required = false) String cursor
    ) {
        return service.list(actor, status, limit, cursor);
    }

    @PostMapping("/disputes/{id}/resolve")
    public ResponseEntity<ReceiptResponse> resolve(
        @AuthenticationPrincipal ActorPrincipal actor,
        @PathVariable("id") UUID id,
        @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
        @Valid @RequestBody DisputeDtos.ResolveDisputeRequest request
    ) {
        UUID opId = UuidUtils.requireUuidV4Header(idempotencyKey);
        return ContractController.toResponse(service.resolve(actor, id, opId, request));
    }
}
