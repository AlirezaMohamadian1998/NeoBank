package com.neobank.neobank.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "A bearer token for API clients.")
public record LoginResponse(
        @Schema(description = "The token to send as `Authorization: Bearer <token>`.", example = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJqYW5lQGV4YW1wbGUuY29tIn0.c2lnbmF0dXJl")
        String accessToken,

        @Schema(description = "Always `Bearer`.", example = "Bearer")
        String tokenType,

        @Schema(description = "Seconds until the token expires.", example = "900")
        long expiresIn
) {
}
