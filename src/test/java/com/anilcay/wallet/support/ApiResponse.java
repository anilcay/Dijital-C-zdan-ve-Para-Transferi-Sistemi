package com.anilcay.wallet.support;

import java.math.BigDecimal;
import java.net.http.HttpHeaders;
import tools.jackson.databind.JsonNode;

/** {@code raw} is the exact response text, {@code body} the same text parsed as JSON. */
public record ApiResponse(int status, String raw, JsonNode body, HttpHeaders headers) {

    public String text(String field) {
        return body.required(field).asString();
    }

    public BigDecimal decimal(String field) {
        return body.required(field).decimalValue();
    }

    /** The "code" field of a ProblemDetail response. */
    public String code() {
        return text("code");
    }
}
