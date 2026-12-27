package com.splitgrid.auth;

import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ApiException;
import com.splitgrid.common.MoneyUtils;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("!migrate & !seed")
@RequestMapping("/api/v1/accounts")
public class AccountController {

    private final JdbcTemplate jdbc;

    public AccountController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/me")
    public AuthDtos.WalletResponse me(@AuthenticationPrincipal ActorPrincipal actor) {
        if (actor.role() == Role.ADMIN) {
            throw new ApiException(ApiErrorCode.FORBIDDEN, "Admin accounts do not have a wallet.");
        }
        var rows = jdbc.query(
            "SELECT id, balance_minor FROM accounts WHERE owner_id = ? AND kind = 'WALLET'",
            (rs, i) -> new AuthDtos.WalletResponse(
                UUID.fromString(rs.getString("id")),
                rs.getLong("balance_minor"),
                MoneyUtils.CURRENCY
            ),
            actor.userId()
        );
        return rows.stream().findFirst()
            .orElseThrow(() -> new ApiException(ApiErrorCode.NOT_FOUND, "Wallet account not found."));
    }
}
