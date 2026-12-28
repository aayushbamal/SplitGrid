package com.splitgrid.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jwt.SignedJWT;
import com.splitgrid.auth.ActorPrincipal;
import com.splitgrid.auth.UserRepository;
import com.splitgrid.common.ApiErrorCode;
import com.splitgrid.common.ErrorResponse;
import com.splitgrid.common.GlobalExceptionHandler;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.util.StringUtils;

@Configuration
@ConditionalOnWebApplication
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        // Spring Security Argon2id default (salt 16B, hash 32B, parallelism 1, memory 16 MiB, iterations 2)
        return Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    public SecretKey jwtSecretKey(AppProperties props) {
        String raw = props.jwt().signingKey();
        if (!StringUtils.hasText(raw)) {
            throw new IllegalStateException("JWT_SIGNING_KEY must be set (>= 32 bytes random secret).");
        }
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(raw.trim());
            if (keyBytes.length < 32) {
                throw new IllegalArgumentException("Decoded key shorter than 32 bytes");
            }
        } catch (IllegalArgumentException ex) {
            byte[] utf8 = raw.trim().getBytes(StandardCharsets.UTF_8);
            if (utf8.length < 32) {
                throw new IllegalStateException("JWT_SIGNING_KEY must be at least 32 bytes (256 bits).");
            }
            keyBytes = utf8;
        }
        return new SecretKeySpec(keyBytes, "HmacSHA256");
    }

    @Bean
    public JwtEncoder jwtEncoder(SecretKey jwtSecretKey, AppProperties props) {
        OctetSequenceKey jwk = new OctetSequenceKey.Builder(jwtSecretKey)
            .keyID(props.jwt().keyId())
            .algorithm(JWSAlgorithm.HS256)
            .build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwk)));
    }

    @Bean
    public JwtDecoder jwtDecoder(SecretKey jwtSecretKey, AppProperties props) {
        AppProperties.JwtProps jwtProps = props.jwt();
        NimbusJwtDecoder delegate = NimbusJwtDecoder
            .withSecretKey(jwtSecretKey)
            .macAlgorithm(MacAlgorithm.HS256)
            .build();

        OAuth2TokenValidator<Jwt> timestamp =
            new JwtTimestampValidator(Duration.ofSeconds(jwtProps.maxClockSkewSeconds()));
        OAuth2TokenValidator<Jwt> issuer = new JwtIssuerValidator(jwtProps.issuer());
        OAuth2TokenValidator<Jwt> audience = jwt -> {
            List<String> aud = jwt.getAudience();
            if (aud != null && aud.contains(jwtProps.audience())) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid audience", null));
        };
        delegate.setJwtValidator(new DelegatingOAuth2TokenValidator<>(timestamp, issuer, audience));

        // Explicit algorithm allowlist (HS256 only) + expected key ID check to reject unknown keys.
        return token -> {
            try {
                SignedJWT parsed = SignedJWT.parse(token);
                String alg = parsed.getHeader().getAlgorithm().getName();
                String kid = parsed.getHeader().getKeyID();
                if (!"HS256".equals(alg)) {
                    throw new JwtException("Disallowed JWT algorithm.");
                }
                if (!StringUtils.hasText(kid) || !jwtProps.keyId().equals(kid)) {
                    throw new JwtException("Unknown JWT key ID.");
                }
            } catch (ParseException ex) {
                throw new JwtException("Malformed JWT.");
            }
            return delegate.decode(token);
        };
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
        HttpSecurity http,
        JwtDecoder jwtDecoder,
        UserRepository userRepository,
        ObjectMapper objectMapper
    ) throws Exception {
        return http
            .csrf(AbstractHttpConfigurer::disable) // Stateless bearer-only API; no cookies
            .cors(AbstractHttpConfigurer::disable) // Same-origin Next.js proxy; cross-origin disabled by default
            .formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/webhooks/courier").permitAll()
                .requestMatchers("/actuator/health/**", "/actuator/info", "/actuator/prometheus").permitAll()
                .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/milestones/*/courier-event").hasRole("ADMIN")
                .requestMatchers("/api/v1/admin/**", "/api/v1/disputes", "/api/v1/disputes/**").hasRole("ADMIN")
                .requestMatchers("/api/v1/**").authenticated()
                .anyRequest().denyAll()
            )
            .oauth2ResourceServer(rs -> rs
                .jwt(jwt -> jwt
                    .decoder(jwtDecoder)
                    .jwtAuthenticationConverter(token -> convertJwtToPrincipal(token, userRepository))
                )
                .authenticationEntryPoint((req, res, ex) -> {
                    if (ex instanceof AuthenticationServiceException) {
                        writeAuthError(req, res, objectMapper, ApiErrorCode.RETRY_LATER,
                            "Authentication database temporarily unavailable. Retain your operation key and retry.");
                        return;
                    }
                    writeAuthError(req, res, objectMapper, ApiErrorCode.AUTH_REQUIRED, "Authentication required.");
                })
            )
            .exceptionHandling(eh -> eh
                .authenticationEntryPoint((req, res, ex) -> {
                    if (ex instanceof AuthenticationServiceException) {
                        writeAuthError(req, res, objectMapper, ApiErrorCode.RETRY_LATER,
                            "Authentication database temporarily unavailable. Retain your operation key and retry.");
                        return;
                    }
                    writeAuthError(req, res, objectMapper, ApiErrorCode.AUTH_REQUIRED, "Authentication required.");
                })
                .accessDeniedHandler((req, res, ex) ->
                    writeAuthError(req, res, objectMapper, ApiErrorCode.FORBIDDEN, "Access denied for this role.")
                )
            )
            .build();
    }

    private AbstractAuthenticationToken convertJwtToPrincipal(Jwt jwt, UserRepository userRepository) {
        UUID userId;
        try {
            userId = UUID.fromString(jwt.getSubject());
        } catch (Exception ex) {
            throw new BadCredentialsException("Invalid subject UUID.");
        }
        // Retry lookup across pooled connections so a single dead YSQL node does not fail auth with 401/500.
        UserRepository.UserRow user = null;
        DataAccessException lastDbError = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                user = userRepository.findById(userId)
                    .filter(UserRepository.UserRow::enabled)
                    .orElseThrow(() -> new BadCredentialsException("Account unavailable or disabled."));
                lastDbError = null;
                break;
            } catch (DataAccessException ex) {
                lastDbError = ex;
            }
        }
        if (lastDbError != null || user == null) {
            throw new AuthenticationServiceException("Unable to verify account status during database failover.", lastDbError);
        }

        ActorPrincipal principal = new ActorPrincipal(user.id(), user.email(), user.role(), user.enabled());
        MDC.put("actorId", user.id().toString());
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_" + user.role().name()));
        return new ActorAuthenticationToken(principal, authorities);
    }

    private void writeAuthError(
        HttpServletRequest req,
        HttpServletResponse res,
        ObjectMapper objectMapper,
        ApiErrorCode code,
        String message
    ) throws IOException {
        res.setStatus(code.status().value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        ErrorResponse body = new ErrorResponse(
            code.name(),
            message,
            GlobalExceptionHandler.requestId(req),
            null,
            code.retryable()
        );
        objectMapper.writeValue(res.getOutputStream(), body);
    }

    static final class ActorAuthenticationToken extends AbstractAuthenticationToken {
        private final ActorPrincipal principal;

        ActorAuthenticationToken(ActorPrincipal principal, List<GrantedAuthority> authorities) {
            super(authorities);
            this.principal = principal;
            setAuthenticated(true);
        }

        @Override
        public Object getCredentials() {
            return "";
        }

        @Override
        public ActorPrincipal getPrincipal() {
            return principal;
        }
    }
}
