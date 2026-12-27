package com.splitgrid.auth;

import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ApiException;
import com.splitgrid.common.RateLimiterService;
import com.splitgrid.config.AppProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

@Service
@Profile("!migrate & !seed")
public class AuthService {

    private static final String GENERIC_LOGIN_ERROR = "Invalid email or password.";

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtEncoder jwtEncoder;
    private final RateLimiterService rateLimiter;
    private final AppProperties.JwtProps jwtProps;
    private final Clock clock;

    // Precomputed Argon2id dummy hash so missing-user logins perform equivalent work.
    private final String dummyHash;

    public AuthService(
        UserRepository users,
        PasswordEncoder passwordEncoder,
        JwtEncoder jwtEncoder,
        RateLimiterService rateLimiter,
        AppProperties props,
        Clock clock
    ) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtEncoder = jwtEncoder;
        this.rateLimiter = rateLimiter;
        this.jwtProps = props.jwt();
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode("splitgrid-dummy-timing-shield-not-a-real-password");
    }

    public AuthDtos.SessionResponse login(AuthDtos.LoginRequest req, String remoteAddr) {
        String normalizedEmail = req.email().trim().toLowerCase(Locale.ROOT);
        rateLimiter.checkLoginAllowed(normalizedEmail, remoteAddr);

        Optional<UserRepository.UserRow> found = users.findByEmail(normalizedEmail);
        String hashToVerify = found.map(UserRepository.UserRow::passwordHash).orElse(dummyHash);
        boolean matches = passwordEncoder.matches(req.password(), hashToVerify);

        if (found.isEmpty() || !found.get().enabled() || !matches) {
            throw new ApiException(ApiErrorCode.AUTH_REQUIRED, GENERIC_LOGIN_ERROR);
        }

        UserRepository.UserRow user = found.get();
        Instant now = clock.instant();
        Instant expiresAt = now.plusSeconds(jwtProps.ttlSeconds());

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256)
            .keyId(jwtProps.keyId())
            .build();

        JwtClaimsSet claims = JwtClaimsSet.builder()
            .issuer(jwtProps.issuer())
            .audience(List.of(jwtProps.audience()))
            .subject(user.id().toString())
            .issuedAt(now)
            .notBefore(now)
            .expiresAt(expiresAt)
            .claim("role", user.role().name())
            .build();

        String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new AuthDtos.SessionResponse(token, expiresAt, user.id(), user.role());
    }
}
