package com.anilcay.wallet.auth;

public record LoginResponse(String accessToken, String tokenType, long expiresIn, String walletNumber) {
}
