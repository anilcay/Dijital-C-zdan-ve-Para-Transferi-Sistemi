package com.anilcay.wallet.common;

/** A rule of the API was broken. Unchecked, so throwing it also rolls the transaction back. */
public class ApiException extends RuntimeException {

    private final ErrorCode errorCode;
    private final String invalidField;

    public ApiException(ErrorCode errorCode) {
        super(errorCode.getDetail());
        this.errorCode = errorCode;
        this.invalidField = null;
    }

    private ApiException(String invalidField, String message) {
        super(message);
        this.errorCode = ErrorCode.VALIDATION_ERROR;
        this.invalidField = invalidField;
    }

    /** For rules that annotations cannot express, such as one parameter depending on another. */
    public static ApiException invalidField(String field, String message) {
        return new ApiException(field, message);
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    /** Null unless created with {@link #invalidField}. */
    public String getInvalidField() {
        return invalidField;
    }
}
