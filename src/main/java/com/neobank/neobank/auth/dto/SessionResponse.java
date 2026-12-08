package com.neobank.neobank.auth.dto;

import java.time.Instant;

public record SessionResponse(
        String id,
        String userAgent,
        Instant signedInAt,
        Instant lastActiveAt,
        boolean current
) {
}
