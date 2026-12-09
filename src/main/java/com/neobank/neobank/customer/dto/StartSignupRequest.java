package com.neobank.neobank.customer.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "Asks for a Signup Link.")
public record StartSignupRequest(
        @Schema(description = "The email to sign up with. Case is ignored.", example = "jane@example.com")
        @NotBlank
        @Email
        @Size(max = 254)
        String email
) {}
