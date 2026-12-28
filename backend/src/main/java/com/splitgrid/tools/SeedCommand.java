package com.splitgrid.tools;

import com.splitgrid.config.AppProperties;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * One-shot deterministic demo fixture seeder run under sg_setup via the 'seed' Spring profile.
 * Matches DATABASE_SCHEMA.md fixed UUIDs and opening balances exactly:
 *   client: 2,000,000 paise (₹20,000)
 *   worker: 0 paise
 *   admin:  no wallet
 *   other:  0 paise
 * Aborts if fixture contains unexpected rows. Never tops up a used wallet.
 */
@Component
@Profile("seed")
public class SeedCommand implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SeedCommand.class);

    public static final UUID CLIENT_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    public static final UUID WORKER_ID = UUID.fromString("00000000-0000-4000-8000-000000000002");
    public static final UUID ADMIN_ID = UUID.fromString("00000000-0000-4000-8000-000000000003");
    public static final UUID OTHER_ID = UUID.fromString("00000000-0000-4000-8000-000000000004");
    public static final UUID SYSTEM_ID = UUID.fromString("00000000-0000-4000-8000-0000000000ff");
    public static final String SYSTEM_EMAIL = "system@splitgrid.internal";

    public static final UUID CLIENT_WALLET_ID = UUID.fromString("00000000-0000-4000-9000-000000000001");
    public static final UUID WORKER_WALLET_ID = UUID.fromString("00000000-0000-4000-9000-000000000002");
    public static final UUID OTHER_WALLET_ID = UUID.fromString("00000000-0000-4000-9000-000000000004");

    private record SeedUser(UUID id, String email, String role, String password, UUID walletId, Long openingMinor) {}

    private final AppProperties.SeedProps seedProps;
    private final PasswordEncoder passwordEncoder = Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();

    public SeedCommand(AppProperties props) {
        this.seedProps = props.seed();
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!StringUtils.hasText(seedProps.jdbcUrl())
            || !StringUtils.hasText(seedProps.user())
            || !StringUtils.hasText(seedProps.password())
            || !StringUtils.hasText(seedProps.clientPassword())
            || !StringUtils.hasText(seedProps.workerPassword())
            || !StringUtils.hasText(seedProps.adminPassword())
            || !StringUtils.hasText(seedProps.otherPassword())) {
            throw new IllegalStateException("SEED_JDBC_URL, DB_SETUP_*, and all four SEED_*_PASSWORD values are required.");
        }

        List<SeedUser> seedUsers = List.of(
            new SeedUser(CLIENT_ID, "client@example.test", "CLIENT", seedProps.clientPassword(), CLIENT_WALLET_ID, 2_000_000L),
            new SeedUser(WORKER_ID, "worker@example.test", "WORKER", seedProps.workerPassword(), WORKER_WALLET_ID, 0L),
            new SeedUser(ADMIN_ID, "admin@example.test", "ADMIN", seedProps.adminPassword(), null, null),
            new SeedUser(OTHER_ID, "other@example.test", "CLIENT", seedProps.otherPassword(), OTHER_WALLET_ID, 0L)
        );

        try (Connection conn = DriverManager.getConnection(seedProps.jdbcUrl(), seedProps.user(), seedProps.password())) {
            conn.setAutoCommit(false);
            try {
                int userCount = queryCount(conn, "SELECT COUNT(*) FROM users WHERE email <> '" + SYSTEM_EMAIL + "'");
                int accountCount = queryCount(conn, "SELECT COUNT(*) FROM accounts");

                if (userCount == 0 && accountCount == 0) {
                    insertSeed(conn, seedUsers);
                    conn.commit();
                    log.info("Demo fixture seeded successfully (4 users, 3 wallets, total opening 2000000 paise).");
                } else {
                    verifyExactSeed(conn, seedUsers, userCount, accountCount);
                    conn.rollback();
                    log.info("Existing demo seed verified identically; no changes applied.");
                }
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            }
        }
    }

    private void insertSeed(Connection conn, List<SeedUser> seedUsers) throws SQLException {
        try (PreparedStatement insUser = conn.prepareStatement(
            "INSERT INTO users (id, email, password_hash, role, enabled) VALUES (?, ?, ?, ?, TRUE)"
        );
             PreparedStatement insWallet = conn.prepareStatement(
                 "INSERT INTO accounts (id, owner_id, contract_id, kind, opening_minor, balance_minor) VALUES (?, ?, NULL, 'WALLET', ?, ?)"
             )) {
            for (SeedUser u : seedUsers) {
                insUser.setObject(1, u.id());
                insUser.setString(2, u.email());
                insUser.setString(3, passwordEncoder.encode(u.password()));
                insUser.setString(4, u.role());
                insUser.executeUpdate();

                if (u.walletId() != null) {
                    insWallet.setObject(1, u.walletId());
                    insWallet.setObject(2, u.id());
                    insWallet.setLong(3, u.openingMinor());
                    insWallet.setLong(4, u.openingMinor());
                    insWallet.executeUpdate();
                }
            }
        }
    }

    private void verifyExactSeed(Connection conn, List<SeedUser> seedUsers, int userCount, int accountCount) throws SQLException {
        if (userCount != 4 || accountCount < 3) {
            throw new IllegalStateException(
                "Aborting seed: nonempty database does not match intended seed (users=" + userCount + ", accounts=" + accountCount + ")."
            );
        }
        try (PreparedStatement ps = conn.prepareStatement("SELECT email, role, enabled FROM users WHERE id = ?")) {
            for (SeedUser u : seedUsers) {
                ps.setObject(1, u.id());
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()
                        || !u.email().equals(rs.getString("email"))
                        || !u.role().equals(rs.getString("role"))
                        || !rs.getBoolean("enabled")) {
                        throw new IllegalStateException("Aborting seed: existing user mismatch for " + u.id());
                    }
                }
            }
        }
        try (PreparedStatement ps = conn.prepareStatement(
            "SELECT id, kind, opening_minor FROM accounts WHERE owner_id = ?"
        )) {
            for (SeedUser u : seedUsers) {
                ps.setObject(1, u.id());
                try (ResultSet rs = ps.executeQuery()) {
                    if (u.walletId() == null) {
                        if (rs.next()) {
                            throw new IllegalStateException("Aborting seed: admin unexpectedly has a wallet.");
                        }
                    } else if (!rs.next()
                        || !u.walletId().equals(UUID.fromString(rs.getString("id")))
                        || !"WALLET".equals(rs.getString("kind"))
                        || rs.getLong("opening_minor") != u.openingMinor()) {
                        throw new IllegalStateException("Aborting seed: wallet mismatch for " + u.id());
                    }
                }
            }
        }
    }

    private int queryCount(Connection conn, String sql) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
