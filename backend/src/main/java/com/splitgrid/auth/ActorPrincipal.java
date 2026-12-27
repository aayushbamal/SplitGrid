package com.splitgrid.auth;

import java.util.UUID;

public record ActorPrincipal(UUID userId, String email, Role role, boolean enabled) {}
