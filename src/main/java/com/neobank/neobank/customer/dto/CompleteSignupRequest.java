package com.neobank.neobank.customer.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = "Finishes Signup with a Signup Link.")
public record CompleteSignupRequest(
        @Schema(description = "The token from the Signup Link in the email.", example = "Xr9vQm2LkP0aTz7bNc4dEf6gHi8jKl1m")
        @NotBlank
        @Size(max = 100)
        String token,

        @Schema(description = "The password to sign in with.", example = "correct-horse-battery", format = "password")
        @NotBlank
        @Size(min = 12, max = 128)
        String password,

        @Schema(
                description = "The customer's full name: letters in any script, spaces, apostrophes, hyphens and dots; "
                        + "a dot must be followed by a space or end the name. Surrounding spaces are removed.",
                example = "Jane Doe",
                pattern = FULL_NAME_PATTERN
        )
        @NotBlank
        @Size(max = 120)
        @Pattern(regexp = FULL_NAME_PATTERN, message = "Full name may only contain letters, spaces, apostrophes, hyphens and dots, and a dot must be followed by a space")
        String fullName
) {
    // The name is shown to other customers and put into emails, so no line breaks, digits, URLs or markup.
    // A dot must be followed by a space, so no domain name a mail client would turn into a link.
    public static final String FULL_NAME_PATTERN = "^(?:[\\p{L}\\p{M}'’ -]|\\.(?= |$))+$";
}
