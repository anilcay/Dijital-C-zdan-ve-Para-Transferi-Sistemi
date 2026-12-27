package com.anilcay.wallet.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

/** Checks shared by every test that expects an error response. */
public final class ErrorAssertions {

    private ErrorAssertions() {
    }

    public static void assertError(ApiResponse response, int status, String code) {
        assertThat(response.status()).as(response.raw()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type").orElse("no content type"))
                .startsWith("application/problem+json");
        assertThat(response.body().required("status").asInt()).isEqualTo(status);
        assertThat(response.code()).isEqualTo(code);
    }

    /** A 400 VALIDATION_ERROR that names the given field in its "errors" list. */
    public static void assertValidationError(ApiResponse response, String field) {
        assertError(response, 400, "VALIDATION_ERROR");
        List<String> fields = new ArrayList<>();
        for (JsonNode error : response.body().required("errors")) {
            fields.add(error.required("field").asString());
            assertThat(error.required("message").asString()).isNotBlank();
        }
        assertThat(fields).as(response.raw()).contains(field);
    }
}
