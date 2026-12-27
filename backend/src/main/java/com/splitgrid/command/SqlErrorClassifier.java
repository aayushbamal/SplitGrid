package com.splitgrid.command;

import java.sql.SQLException;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves SQL errors across chained SQLException / cause trees per ARCHITECTURE.md.
 * Distinguishes known aborts (40001, 40P01), unique violations (23505), and uncertain transport/commit failures.
 */
public final class SqlErrorClassifier {

    public enum Kind {
        RETRYABLE_ABORT,     // 40001 serialization failure, 40P01 deadlock
        UNIQUE_VIOLATION,    // 23505
        UNCERTAIN_COMMIT,    // connection drop, socket timeout, broken pipe, tx commit error
        UNAVAILABLE,         // pool timeout or unable to acquire connection before submission
        NON_RETRYABLE
    }

    public record Classification(Kind kind, String sqlState, String constraintName) {}

    private static final Pattern CONSTRAINT_PATTERN = Pattern.compile("constraint \"([^\"]+)\"", Pattern.CASE_INSENSITIVE);

    private SqlErrorClassifier() {}

    public static Classification classify(Throwable throwable, boolean duringCommitOrWrite) {
        SQLException sqlEx = findSqlException(throwable).orElse(null);
        if (sqlEx != null) {
            String state = sqlEx.getSQLState();
            if (state != null) {
                if ("40001".equals(state) || "40P01".equals(state)) {
                    return new Classification(Kind.RETRYABLE_ABORT, state, null);
                }
                if ("23505".equals(state)) {
                    return new Classification(Kind.UNIQUE_VIOLATION, state, extractConstraint(sqlEx));
                }
                // Connection / communication / admin shutdown exceptions
                if (state.startsWith("08") || "57P01".equals(state) || "57P02".equals(state) || "57P03".equals(state)) {
                    return new Classification(
                        duringCommitOrWrite ? Kind.UNCERTAIN_COMMIT : Kind.UNAVAILABLE,
                        state,
                        null
                    );
                }
                if ("57014".equals(state)) { // query canceled / statement timeout
                    return new Classification(
                        duringCommitOrWrite ? Kind.UNCERTAIN_COMMIT : Kind.UNAVAILABLE,
                        state,
                        null
                    );
                }
            }
            String msg = safeLower(sqlEx.getMessage());
            if (msg.contains("connection reset") || msg.contains("eof") || msg.contains("broken pipe")
                || msg.contains("read timed out") || msg.contains("sockettimeout")
                || msg.contains("tablet") && msg.contains("leader")) {
                return new Classification(
                    duringCommitOrWrite ? Kind.UNCERTAIN_COMMIT : Kind.UNAVAILABLE,
                    state,
                    null
                );
            }
        }

        // Check wrapper messages (e.g., Hikari pool exhaustion / CannotGetJdbcConnectionException)
        Throwable cur = throwable;
        while (cur != null) {
            String simple = cur.getClass().getSimpleName().toLowerCase(Locale.ROOT);
            String msg = safeLower(cur.getMessage());
            if (simple.contains("cannotgetjdbcconnection")
                || msg.contains("connection is not available")
                || msg.contains("pool") && msg.contains("timeout")) {
                return new Classification(Kind.UNAVAILABLE, null, null);
            }
            if (simple.contains("transactionsystemexception")
                || simple.contains("sockettimeoutexception")
                || simple.contains("eofexception")
                || simple.contains("connectexception")) {
                return new Classification(
                    duringCommitOrWrite ? Kind.UNCERTAIN_COMMIT : Kind.UNAVAILABLE,
                    null,
                    null
                );
            }
            cur = cur.getCause() == cur ? null : cur.getCause();
        }

        return new Classification(Kind.NON_RETRYABLE, sqlEx != null ? sqlEx.getSQLState() : null, null);
    }

    private static Optional<SQLException> findSqlException(Throwable root) {
        Throwable cur = root;
        int guard = 0;
        while (cur != null && guard++ < 20) {
            if (cur instanceof SQLException sql) {
                SQLException candidate = sql;
                while (candidate != null && guard++ < 40) {
                    if (candidate.getSQLState() != null && !candidate.getSQLState().isBlank()) {
                        return Optional.of(candidate);
                    }
                    candidate = candidate.getNextException();
                }
                return Optional.of(sql);
            }
            cur = cur.getCause() == cur ? null : cur.getCause();
        }
        return Optional.empty();
    }

    private static String extractConstraint(SQLException ex) {
        SQLException cur = ex;
        int guard = 0;
        while (cur != null && guard++ < 10) {
            String msg = cur.getMessage();
            if (msg != null) {
                Matcher m = CONSTRAINT_PATTERN.matcher(msg);
                if (m.find()) {
                    return m.group(1).toLowerCase(Locale.ROOT);
                }
            }
            cur = cur.getNextException();
        }
        return "";
    }

    private static String safeLower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }
}
