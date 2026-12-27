package com.splitgrid.command;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.TransactionSystemException;

class SqlErrorClassifierTest {

    @Test
    void classifies40001And40P01InChainedException() {
        SQLException inner = new SQLException("could not serialize access", "40001");
        Exception wrapped = new CannotAcquireLockException("wrap", inner);
        var cls = SqlErrorClassifier.classify(wrapped, true);
        assertThat(cls.kind()).isEqualTo(SqlErrorClassifier.Kind.RETRYABLE_ABORT);
        assertThat(cls.sqlState()).isEqualTo("40001");

        SQLException deadlock = new SQLException("deadlock detected", "40P01");
        assertThat(SqlErrorClassifier.classify(deadlock, true).kind())
            .isEqualTo(SqlErrorClassifier.Kind.RETRYABLE_ABORT);
    }

    @Test
    void extractsUniqueConstraintName() {
        SQLException uq = new SQLException(
            "duplicate key value violates unique constraint \"uq_settlement\"", "23505"
        );
        var cls = SqlErrorClassifier.classify(uq, true);
        assertThat(cls.kind()).isEqualTo(SqlErrorClassifier.Kind.UNIQUE_VIOLATION);
        assertThat(cls.constraintName()).isEqualTo("uq_settlement");
    }

    @Test
    void classifiesConnectionDropDuringWriteAsUncertainCommit() {
        SQLException drop = new SQLException("connection reset", "08006");
        assertThat(SqlErrorClassifier.classify(drop, true).kind())
            .isEqualTo(SqlErrorClassifier.Kind.UNCERTAIN_COMMIT);
        assertThat(SqlErrorClassifier.classify(drop, false).kind())
            .isEqualTo(SqlErrorClassifier.Kind.UNAVAILABLE);
        assertThat(SqlErrorClassifier.classify(new TransactionSystemException("commit err"), true).kind())
            .isEqualTo(SqlErrorClassifier.Kind.UNCERTAIN_COMMIT);
    }

    @Test
    void classifiesPoolExhaustionAsUnavailable() {
        var cls = SqlErrorClassifier.classify(new CannotGetJdbcConnectionException("pool timeout"), false);
        assertThat(cls.kind()).isEqualTo(SqlErrorClassifier.Kind.UNAVAILABLE);
    }
}
