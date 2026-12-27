package com.anilcay.wallet.auth;

import static com.anilcay.wallet.support.ErrorAssertions.assertError;
import static com.anilcay.wallet.support.ErrorAssertions.assertValidationError;
import static org.assertj.core.api.Assertions.assertThat;

import com.anilcay.wallet.support.ApiResponse;
import com.anilcay.wallet.support.IntegrationTest;
import com.anilcay.wallet.support.TestUser;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AuthTest extends IntegrationTest {

    private static final Instant LOGIN_TIME = Instant.parse("2026-12-27T09:30:00Z");

    // --- Register ---

    @Test
    void registerCreatesUserWithEmptyWallet() {
        ApiResponse response = register("ayse@example.com", PASSWORD);

        assertThat(response.status()).as(response.raw()).isEqualTo(201);
        assertThat(response.body().size()).as("only email and walletNumber").isEqualTo(2);
        assertThat(response.text("email")).isEqualTo("ayse@example.com");
        assertThat(response.text("walletNumber")).matches("[1-9][0-9]{11}");

        ApiResponse login = login("ayse@example.com", PASSWORD);
        ApiResponse wallet = get("/api/wallets/" + response.text("walletNumber"), login.text("accessToken"));
        assertThat(wallet.status()).as(wallet.raw()).isEqualTo(200);
        assertThat(wallet.raw()).contains("\"balance\":0.00");
    }

    @Test
    void emailIsTrimmedAndLowerCasedEvenOnATurkishMachine() {
        Locale originalLocale = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        try {
            ApiResponse response = register("  AYSE.ILGIN@EXAMPLE.COM ", PASSWORD);

            assertThat(response.status()).as(response.raw()).isEqualTo(201);
            assertThat(response.text("email")).isEqualTo("ayse.ilgin@example.com");
            assertThat(jdbc.queryForObject("SELECT email FROM users", String.class))
                    .isEqualTo("ayse.ilgin@example.com");
            assertThat(login("  AYSE.ILGIN@EXAMPLE.COM ", PASSWORD).status()).isEqualTo(200);
        } finally {
            Locale.setDefault(originalLocale);
        }
    }

    @Test
    void duplicateEmailIsRejectedEvenInDifferentCase() {
        assertThat(register("ayse@example.com", PASSWORD).status()).isEqualTo(201);

        assertError(register("ayse@example.com", PASSWORD), 409, "EMAIL_ALREADY_EXISTS");
        assertError(register("AYSE@example.com", PASSWORD), 409, "EMAIL_ALREADY_EXISTS");

        assertThat(countRows("users")).isEqualTo(1);
        assertThat(countRows("wallets")).isEqualTo(1);
    }

    @Test
    void concurrentRegistrationWithSameEmailCreatesOneUser() throws Exception {
        List<ApiResponse> responses = runAtTheSameTime(
                Collections.nCopies(8, () -> register("ayse@example.com", PASSWORD)));

        List<ApiResponse> created = responses.stream().filter(r -> r.status() == 201).toList();
        List<ApiResponse> rejected = responses.stream().filter(r -> r.status() != 201).toList();
        assertThat(created).as("responses: %s", responses).hasSize(1);
        assertThat(rejected).allSatisfy(r -> assertError(r, 409, "EMAIL_ALREADY_EXISTS"));
        assertThat(countRows("users")).isEqualTo(1);
        assertThat(countRows("wallets")).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "not-an-email", "ayse@", "@example.com"})
    void invalidEmailIsRejected(String email) {
        assertValidationError(register(email, PASSWORD), "email");
        assertThat(countRows("users")).isZero();
    }

    @Test
    void emailCanHaveAtMost254Characters() {
        String domain = ("b".repeat(60) + ".").repeat(4) + "com"; // 247 characters
        String longestAllowed = "a".repeat(6) + "@" + domain;
        assertThat(longestAllowed).hasSize(254);

        assertValidationError(register("a" + longestAllowed, PASSWORD), "email");
        ApiResponse accepted = register(longestAllowed, PASSWORD);
        assertThat(accepted.status()).as(accepted.raw()).isEqualTo(201);
    }

    @Test
    void missingEmailAndPasswordAreBothReported() {
        ApiResponse response = post("/api/auth/register", null, null, "{}");

        assertValidationError(response, "email");
        assertValidationError(response, "password");
    }

    @Test
    void passwordNeedsAtLeast8Characters() {
        assertValidationError(register("ayse@example.com", "1234567"), "password");
        assertThat(register("ayse@example.com", "12345678").status()).isEqualTo(201);
    }

    @Test
    void passwordCanHaveAtMost72Utf8Bytes() {
        // The letter ş is one character but two bytes in UTF-8.
        assertValidationError(register("ayse@example.com", "ş".repeat(36) + "a"), "password");
        assertThat(countRows("users")).isZero();

        assertThat(register("ayse@example.com", "ş".repeat(36)).status()).isEqualTo(201);
    }

    @Test
    void passwordIsStoredOnlyAsBcryptHash() {
        register("ayse@example.com", PASSWORD);

        String stored = jdbc.queryForObject("SELECT password_hash FROM users", String.class);
        assertThat(stored).contains("$2").doesNotContain(PASSWORD);
    }

    // --- Login ---

    @Test
    void loginReturnsTokenAndWalletNumber() throws Exception {
        String walletNumber = register("ayse@example.com", PASSWORD).text("walletNumber");

        ApiResponse response = login("ayse@example.com", PASSWORD);

        assertThat(response.status()).as(response.raw()).isEqualTo(200);
        assertThat(response.body().size()).isEqualTo(4);
        assertThat(response.text("tokenType")).isEqualTo("Bearer");
        assertThat(response.body().required("expiresIn").asInt()).isEqualTo(900);
        assertThat(response.text("walletNumber")).isEqualTo(walletNumber);

        SignedJWT token = SignedJWT.parse(response.text("accessToken"));
        String userId = jdbc.queryForObject("SELECT id FROM users", Long.class).toString();
        assertThat(token.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.HS256);
        assertThat(token.getJWTClaimsSet().getSubject()).isEqualTo(userId);
    }

    @Test
    void unknownEmailAndWrongPasswordGetTheSameAnswer() {
        register("ayse@example.com", PASSWORD);

        ApiResponse wrongPassword = login("ayse@example.com", "wrong-password");
        ApiResponse unknownEmail = login("nobody@example.com", PASSWORD);

        assertError(wrongPassword, 401, "INVALID_CREDENTIALS");
        assertError(unknownEmail, 401, "INVALID_CREDENTIALS");
        assertThat(unknownEmail.raw()).isEqualTo(wrongPassword.raw());
    }

    // --- Token ---

    @Test
    void missingTokenIsRejected() {
        TestUser ayse = newUser("ayse");

        assertUnauthorized(ayse, null);
    }

    @Test
    void garbageTokenIsRejected() {
        TestUser ayse = newUser("ayse");

        assertUnauthorized(ayse, "this-is-not-a-token");
    }

    @Test
    void tokenWithAnotherUsersPayloadIsRejected() {
        TestUser ayse = newUser("ayse");
        TestUser mehmet = newUser("mehmet");
        String[] ayseParts = ayse.token().split("\\.");
        String[] mehmetParts = mehmet.token().split("\\.");

        // Mehmet's payload with the signature of Ayse's token.
        String tampered = mehmetParts[0] + "." + mehmetParts[1] + "." + ayseParts[2];

        assertUnauthorized(mehmet, tampered);
    }

    @Test
    void tokenSignedWithAnotherSecretIsRejected() throws Exception {
        TestUser ayse = newUser("ayse");
        SignedJWT real = SignedJWT.parse(ayse.token());

        SignedJWT forged = new SignedJWT(real.getHeader(), real.getJWTClaimsSet());
        forged.sign(new MACSigner("another-secret-another-secret-32-bytes"));

        assertUnauthorized(ayse, forged.serialize());
    }

    @Test
    void unsignedTokenIsRejected() throws Exception {
        TestUser ayse = newUser("ayse");
        JWTClaimsSet claims = SignedJWT.parse(ayse.token()).getJWTClaimsSet();

        assertUnauthorized(ayse, new PlainJWT(claims).serialize());
    }

    @Test
    void tokenWorksUntilItExpiresAfter15Minutes() {
        clock.setInstant(LOGIN_TIME);
        TestUser ayse = newUser("ayse");

        clock.setInstant(LOGIN_TIME.plusSeconds(899));
        assertThat(get("/api/wallets/" + ayse.walletNumber(), ayse.token()).status()).isEqualTo(200);

        clock.setInstant(LOGIN_TIME.plusSeconds(901));
        assertUnauthorized(ayse, ayse.token());
    }

    // --- Helpers ---

    private void assertUnauthorized(TestUser owner, String token) {
        assertError(get("/api/wallets/" + owner.walletNumber(), token), 401, "UNAUTHORIZED");
    }

    private ApiResponse register(String email, String password) {
        return post("/api/auth/register", null, null, credentials(email, password));
    }

    private ApiResponse login(String email, String password) {
        return post("/api/auth/login", null, null, credentials(email, password));
    }

    private static String credentials(String email, String password) {
        return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }
}
