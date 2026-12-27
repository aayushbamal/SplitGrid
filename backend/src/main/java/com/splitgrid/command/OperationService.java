package com.splitgrid.command;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitgrid.auth.ActorPrincipal;
import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ApiException;
import com.splitgrid.common.ReceiptResponse;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Strong-consistency actor-scoped lookup for committed operations.
 * Never returns another actor's receipt. Never uses follower reads.
 */
@Service
@Profile("!migrate & !seed")
public class OperationService {

    public record OperationResponse(
        UUID operationId,
        String state,
        int originalStatus,
        ReceiptResponse receipt
    ) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public OperationService(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OperationResponse findOwnCommitted(ActorPrincipal actor, UUID operationId) {
        var rows = jdbc.query(
            """
            SELECT http_status, response_body::text AS body_text
            FROM idempotency_keys
            WHERE actor_id = ? AND operation_id = ?
              AND http_status IS NOT NULL AND response_body IS NOT NULL
            """,
            (rs, i) -> new Row(rs.getInt("http_status"), rs.getString("body_text")),
            actor.userId(),
            operationId
        );

        if (rows.isEmpty()) {
            throw new ApiException(
                ApiErrorCode.OPERATION_NOT_VISIBLE,
                "No committed record is visible for this operation key yet.",
                operationId
            );
        }
        Row row = rows.get(0);
        try {
            ReceiptResponse receipt = objectMapper.readValue(row.bodyText(), ReceiptResponse.class);
            return new OperationResponse(operationId, "COMMITTED", row.httpStatus(), receipt);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Corrupt stored receipt JSON.", ex);
        }
    }

    private record Row(int httpStatus, String bodyText) {}
}
