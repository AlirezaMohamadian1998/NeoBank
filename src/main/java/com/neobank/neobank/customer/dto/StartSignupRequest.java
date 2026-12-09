package com.neobank.neobank.customer.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record StartSignupRequest(
        @NotBlank
        @Email
        @Size(max = 254)
        String email
) {}
