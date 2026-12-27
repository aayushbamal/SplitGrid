package com.splitgrid.proof;

import com.splitgrid.auth.ActorPrincipal;
import com.splitgrid.common.ReceiptResponse;
import com.splitgrid.common.UuidUtils;
import com.splitgrid.contract.ContractController;
import com.splitgrid.contract.ContractDtos;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("!migrate & !seed")
@RequestMapping("/api/v1/milestones")
public class ProofController {

    private final ProofService proofService;

    public ProofController(ProofService proofService) {
        this.proofService = proofService;
    }

    @PostMapping("/{id}/proof/qr")
    public ResponseEntity<ProofDtos.ProofResponse> issueQr(
        @AuthenticationPrincipal ActorPrincipal actor,
        @PathVariable("id") UUID id,
        @Valid @RequestBody ContractDtos.EmptyRequest body
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(proofService.issueQr(actor, id));
    }

    @PostMapping("/{id}/verify")
    public ResponseEntity<ReceiptResponse> verify(
        @AuthenticationPrincipal ActorPrincipal actor,
        @PathVariable("id") UUID id,
        @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
        @Valid @RequestBody ProofDtos.VerifyMilestoneRequest request
    ) {
        UUID opId = UuidUtils.requireUuidV4Header(idempotencyKey);
        return ContractController.toResponse(proofService.verifyAndRelease(actor, id, opId, request));
    }
}
