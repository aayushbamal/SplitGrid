package com.splitgrid.command;

import com.splitgrid.auth.ActorPrincipal;
import java.util.UUID;

public record CommandContext(
    ActorPrincipal actor,
    UUID operationId,
    String requestHash,
    String method,
    String path
) {}
