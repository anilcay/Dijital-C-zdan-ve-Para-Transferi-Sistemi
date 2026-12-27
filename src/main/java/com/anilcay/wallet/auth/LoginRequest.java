package com.anilcay.wallet.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

// No length rule for the password: a too short or too long one is simply a wrong password (401).
public record LoginRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotEmpty String password) {

    public LoginRequest {
        email = User.normalizeEmail(email);
    }
}
