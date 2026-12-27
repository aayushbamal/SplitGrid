package com.splitgrid.ledger;

import com.splitgrid.auth.ActorPrincipal;
import com.splitgrid.common.PageResponse;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("!migrate & !seed")
@RequestMapping("/api/v1/transactions")
public class TransactionController {

    private final TransactionQueryService service;

    public TransactionController(TransactionQueryService service) {
        this.service = service;
    }

    @GetMapping
    public PageResponse<TransferResponse> list(
        @AuthenticationPrincipal ActorPrincipal actor,
        @RequestParam(name = "contractId", required = false) UUID contractId,
        @RequestParam(name = "limit", required = false) Integer limit,
        @RequestParam(name = "cursor", required = false) String cursor
    ) {
        return service.list(actor, contractId, limit, cursor);
    }
}
