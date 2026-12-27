package com.splitgrid.auth;

import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("!migrate & !seed")
public class UserRepository {

    public record UserRow(UUID id, String email, String passwordHash, Role role, boolean enabled) {}

    private final JdbcTemplate jdbc;

    public UserRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UserRow> findByEmail(String normalizedEmail) {
        var rows = jdbc.query(
            "SELECT id, email, password_hash, role, enabled FROM users WHERE email = ?",
            (rs, i) -> new UserRow(
                UUID.fromString(rs.getString("id")),
                rs.getString("email"),
                rs.getString("password_hash"),
                Role.valueOf(rs.getString("role")),
                rs.getBoolean("enabled")
            ),
            normalizedEmail
        );
        return rows.stream().findFirst();
    }

    public Optional<UserRow> findById(UUID id) {
        var rows = jdbc.query(
            "SELECT id, email, password_hash, role, enabled FROM users WHERE id = ?",
            (rs, i) -> new UserRow(
                UUID.fromString(rs.getString("id")),
                rs.getString("email"),
                rs.getString("password_hash"),
                Role.valueOf(rs.getString("role")),
                rs.getBoolean("enabled")
            ),
            id
        );
        return rows.stream().findFirst();
    }
}
