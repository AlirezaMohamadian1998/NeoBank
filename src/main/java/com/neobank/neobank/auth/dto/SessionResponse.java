package com.neobank.neobank.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(description = "One of the customer's signed-in sessions.")
public record SessionResponse(
        @Schema(description = "The session's id, to end it with. It is not the session cookie's value.", example = "q3Jx0bQ8m7VbZr5sWk2LcN1dYp4eTf6gHu9iAo3jKl0")
        String id,

        @Schema(description = "The browser or client that signed in, cut to 255 characters; null if it sent none.", example = "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
        String userAgent,

        @Schema(description = "When the session started.", example = "2026-12-09T08:15:30Z")
        Instant signedInAt,

        @Schema(description = "When the session was last used.", example = "2026-12-09T09:02:11Z")
        Instant lastActiveAt,

        @Schema(description = "Whether this is the session making the request.", example = "true")
        boolean current
) {
}
