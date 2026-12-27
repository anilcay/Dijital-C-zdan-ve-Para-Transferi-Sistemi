package com.anilcay.wallet;

import static com.anilcay.wallet.support.ErrorAssertions.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.anilcay.wallet.support.ApiResponse;
import com.anilcay.wallet.support.IntegrationTest;
import com.anilcay.wallet.support.TestUser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.web.server.LocalServerPort;

class ErrorResponseTest extends IntegrationTest {

    @LocalServerPort
    private int serverPort;

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"{\"email\":", "not json"})
    void missingOrUnreadableBodyIsRejected(String body) {
        assertError(post("/api/auth/login", null, null, body), 400, "MALFORMED_REQUEST");
    }

    @Test
    void wrongMethodIsRejected() {
        TestUser ayse = newUser("ayse");

        ApiResponse response = send("DELETE", "/api/wallets/" + ayse.walletNumber(), ayse.token(), null, null);

        assertError(response, 405, "METHOD_NOT_ALLOWED");
    }

    @Test
    void bodyThatIsNotJsonTypeIsRejected() throws Exception {
        // The shared helper always sends JSON, so this request is built by hand.
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + serverPort + "/api/auth/login"))
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString("hello"))
                .build();

        HttpResponse<String> response;
        try (HttpClient client = HttpClient.newHttpClient()) {
            response = client.send(request, HttpResponse.BodyHandlers.ofString());
        }

        assertThat(response.statusCode()).as(response.body()).isEqualTo(415);
        assertThat(response.headers().firstValue("Content-Type").orElse("no content type"))
                .startsWith("application/problem+json");
        assertThat(response.body()).contains("\"code\":\"UNSUPPORTED_MEDIA_TYPE\"");
    }

    @Test
    void unknownPathIsNotFoundOnlyWithAToken() {
        TestUser ayse = newUser("ayse");

        assertError(get("/api/no-such-path", ayse.token()), 404, "NOT_FOUND");
        assertError(get("/api/no-such-path", null), 401, "UNAUTHORIZED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/v3/api-docs"})
    void publicPathsNeedNoToken(String path) {
        ApiResponse response = get(path, null);

        assertThat(response.status()).as(response.raw()).isEqualTo(200);
    }
}
