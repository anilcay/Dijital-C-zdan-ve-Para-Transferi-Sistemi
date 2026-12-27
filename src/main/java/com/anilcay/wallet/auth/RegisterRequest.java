package com.anilcay.wallet.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotNull @Size(min = 8) @MaxUtf8Bytes(AuthService.MAX_PASSWORD_BYTES) String password) {

    // Normalized before validation, so surrounding spaces do not make a valid email invalid.
    public RegisterRequest {
        email = User.normalizeEmail(email);
    }
}
