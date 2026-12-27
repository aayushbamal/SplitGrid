package com.splitgrid.contract;

import com.splitgrid.auth.ActorPrincipal;
import com.splitgrid.command.CommandOutcome;
import com.splitgrid.common.PageResponse;
import com.splitgrid.common.ReceiptResponse;
import com.splitgrid.common.UuidUtils;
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
public class ContractController {

    private final ContractService service;

    public ContractController(ContractService service) {
        this.service = service;
    }

    @PostMapping("/contracts")
    public ResponseEntity<ReceiptResponse> create(
        @AuthenticationPrincipal ActorPrincipal actor,
        @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
        @Valid @RequestBody ContractDtos.CreateContractRequest request
    ) {
        UUID opId = UuidUtils.requireUuidV4Header(idempotencyKey);
        return toResponse(service.create(actor, opId, request));
    }

    @GetMapping("/contracts")
    public PageResponse<ContractDtos.ContractResponse> list(
        @AuthenticationPrincipal ActorPrincipal actor,
        @RequestParam(name = "limit", required = false) Integer limit,
        @RequestParam(name = "cursor", required = false) String cursor
    ) {
        return service.list(actor, limit, cursor);
    }

    @GetMapping("/contracts/{id}")
    public ContractDtos.ContractResponse get(
        @AuthenticationPrincipal ActorPrincipal actor,
        @PathVariable("id") UUID id
    ) {
        return service.get(actor, id);
    }

    @PostMapping("/contracts/{id}/accept")
    public ResponseEntity<ReceiptResponse> accept(
        @AuthenticationPrincipal ActorPrincipal actor,
        @PathVariable("id") UUID id,
        @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
        @Valid @RequestBody ContractDtos.EmptyRequest body
    ) {
        UUID opId = UuidUtils.requireUuidV4Header(idempotencyKey);
        return toResponse(service.accept(actor, id, opId));
    }

    @PostMapping("/contracts/{id}/fund")
    public ResponseEntity<ReceiptResponse> fund(
        @AuthenticationPrincipal ActorPrincipal actor,
        @PathVariable("id") UUID id,
        @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
        @Valid @RequestBody ContractDtos.EmptyRequest body
    ) {
        UUID opId = UuidUtils.requireUuidV4Header(idempotencyKey);
        return toResponse(service.fund(actor, id, opId));
    }

    @PostMapping("/milestones/{id}/submit")
    public ResponseEntity<ReceiptResponse> submit(
        @AuthenticationPrincipal ActorPrincipal actor,
        @PathVariable("id") UUID id,
        @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
        @Valid @RequestBody ContractDtos.EmptyRequest body
    ) {
        UUID opId = UuidUtils.requireUuidV4Header(idempotencyKey);
        return toResponse(service.submitMilestone(actor, id, opId));
    }

    public static ResponseEntity<ReceiptResponse> toResponse(CommandOutcome outcome) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(outcome.httpStatus());
        if (outcome.replayed()) {
            builder.header("Idempotency-Replayed", "true");
        }
        return builder.body(outcome.receipt());
    }
}
