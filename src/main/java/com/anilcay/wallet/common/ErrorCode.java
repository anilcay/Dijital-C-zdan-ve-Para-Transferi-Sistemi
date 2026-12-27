package com.anilcay.wallet.common;

import org.springframework.http.HttpStatus;

public enum ErrorCode {

    VALIDATION_ERROR(HttpStatus.BAD_REQUEST, "One or more values are invalid."),
    MALFORMED_REQUEST(HttpStatus.BAD_REQUEST, "The request is missing a body or cannot be read."),
    IDEMPOTENCY_KEY_INVALID(HttpStatus.BAD_REQUEST,
            "The Idempotency-Key header is required: 1-64 letters, digits, '-' or '_'."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "A valid access token is required."),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Email or password is incorrect."),
    WALLET_NOT_FOUND(HttpStatus.NOT_FOUND, "Wallet not found."),
    RECEIVER_NOT_FOUND(HttpStatus.NOT_FOUND, "Receiver wallet not found."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "The requested path does not exist."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "This method is not supported for the requested path."),
    NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE, "Responses are only available as JSON."),
    EMAIL_ALREADY_EXISTS(HttpStatus.CONFLICT, "This email is already registered."),
    IDEMPOTENCY_KEY_CONFLICT(HttpStatus.CONFLICT, "This Idempotency-Key was already used for a different request."),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "The request body must be JSON."),
    INSUFFICIENT_BALANCE(HttpStatus.UNPROCESSABLE_CONTENT, "Balance is not sufficient for this transfer."),
    DAILY_LIMIT_EXCEEDED(HttpStatus.UNPROCESSABLE_CONTENT, "This transfer would exceed the daily transfer limit."),
    SELF_TRANSFER(HttpStatus.UNPROCESSABLE_CONTENT, "Sender and receiver must be different wallets."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred.");

    private final HttpStatus status;
    private final String detail;

    ErrorCode(HttpStatus status, String detail) {
        this.status = status;
        this.detail = detail;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getDetail() {
        return detail;
    }
}
