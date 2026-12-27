package com.splitgrid.ledger;

import com.splitgrid.auth.ActorPrincipal;
import com.splitgrid.auth.Role;
import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ApiException;
import com.splitgrid.common.CursorCodec;
import com.splitgrid.common.PageResponse;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("!migrate & !seed")
public class TransactionQueryService {

    private final JdbcTemplate jdbc;

    public TransactionQueryService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public PageResponse<TransferResponse> list(
        ActorPrincipal actor,
        UUID contractId,
        Integer limitParam,
        String cursorParam
    ) {
        int limit = CursorCodec.normalizeLimit(limitParam);
        CursorCodec.Cursor cursor = CursorCodec.decode(cursorParam);

        if (contractId != null && actor.role() != Role.ADMIN) {
            var access = jdbc.query(
                "SELECT id FROM contracts WHERE id = ? AND (client_id = ? OR worker_id = ?)",
                (rs, i) -> rs.getString(1),
                contractId, actor.userId(), actor.userId()
            );
            if (access.isEmpty()) {
                throw new ApiException(ApiErrorCode.NOT_FOUND, "Contract not found.");
            }
        }

        StringBuilder sql = new StringBuilder("""
            SELECT t.id, COALESCE(t.funding_contract_id, m.contract_id) AS contract_id,
                   t.milestone_id, t.kind, t.amount_minor, t.created_at
            FROM ledger_transactions t
            LEFT JOIN milestones m ON m.id = t.milestone_id
            JOIN contracts c ON c.id = COALESCE(t.funding_contract_id, m.contract_id)
            WHERE 1=1
            """);
        List<Object> args = new ArrayList<>();

        if (actor.role() != Role.ADMIN) {
            sql.append(" AND (c.client_id = ? OR c.worker_id = ?) ");
            args.add(actor.userId());
            args.add(actor.userId());
        }
        if (contractId != null) {
            sql.append(" AND c.id = ? ");
            args.add(contractId);
        }
        if (cursor != null) {
            sql.append(" AND (t.created_at < ? OR (t.created_at = ? AND t.id < ?)) ");
            Timestamp ts = Timestamp.from(cursor.createdAt());
            args.add(ts);
            args.add(ts);
            args.add(cursor.id());
        }
        sql.append(" ORDER BY t.created_at DESC, t.id DESC LIMIT ? ");
        args.add(limit + 1);

        List<TransferResponse> rows = jdbc.query(
            sql.toString(),
            (rs, i) -> new TransferResponse(
                UUID.fromString(rs.getString("id")),
                UUID.fromString(rs.getString("contract_id")),
                rs.getString("milestone_id") == null ? null : UUID.fromString(rs.getString("milestone_id")),
                rs.getString("kind"),
                rs.getLong("amount_minor"),
                rs.getTimestamp("created_at").toInstant()
            ),
            args.toArray()
        );

        String nextCursor = null;
        if (rows.size() > limit) {
            rows = rows.subList(0, limit);
            TransferResponse last = rows.get(rows.size() - 1);
            nextCursor = CursorCodec.encode(last.createdAt(), last.transactionId());
        }
        return new PageResponse<>(rows, nextCursor);
    }
}
