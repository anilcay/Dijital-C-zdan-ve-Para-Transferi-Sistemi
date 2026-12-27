package com.anilcay.wallet;

import static com.anilcay.wallet.support.ErrorAssertions.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.anilcay.wallet.support.ApiResponse;
import com.anilcay.wallet.support.IntegrationTest;
import com.anilcay.wallet.support.TestUser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ErrorResponseTest extends IntegrationTest {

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

    @ParameterizedTest
    @ValueSource(strings = {"text/plain", "application/xml", "application/yaml", "multipart/form-data"})
    void bodyThatIsNotJsonIsRejected(String contentType) {
        ApiResponse response = postWithHeaders("/api/auth/login", null, null, contentType, "*/*", "hello");

        assertError(response, 415, "UNSUPPORTED_MEDIA_TYPE");
    }

    /** The answer cannot be written in the wanted format, so the request must not be carried out at all. */
    @ParameterizedTest
    @ValueSource(strings = {"application/xml", "application/yaml"})
    void requestThatDoesNotAcceptJsonChangesNothing(String accept) {
        TestUser ayse = newUserWithBalance("ayse", "100.00");
        TestUser mehmet = newUser("mehmet");
        String json = "application/json";

        ApiResponse register = postWithHeaders("/api/auth/register", null, null, json, accept,
                "{\"email\":\"zeynep@example.com\",\"password\":\"" + PASSWORD + "\"}");
        ApiResponse deposit = postWithHeaders("/api/wallets/" + ayse.walletNumber() + "/deposits",
                ayse.token(), newKey(), json, accept, "{\"amount\":10.00}");
        ApiResponse transfer = postWithHeaders("/api/transfers", ayse.token(), newKey(), json, accept,
                "{\"receiverWalletNumber\":\"" + mehmet.walletNumber() + "\",\"amount\":10.00}");

        assertError(register, 406, "NOT_ACCEPTABLE");
        assertError(deposit, 406, "NOT_ACCEPTABLE");
        assertError(transfer, 406, "NOT_ACCEPTABLE");
        assertThat(countRows("users")).isEqualTo(2);
        assertThat(balanceOf(ayse)).isEqualByComparingTo("100.00");
        assertThat(countRows("ledger_entries")).isEqualTo(1);
        assertThat(countRows("idempotency_keys")).isEqualTo(1);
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
