package com.anilcay.wallet.wallet;

import static com.anilcay.wallet.support.ErrorAssertions.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.anilcay.wallet.support.ApiResponse;
import com.anilcay.wallet.support.IntegrationTest;
import com.anilcay.wallet.support.TestUser;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class DepositIdempotencyTest extends IntegrationTest {

    @Test
    void repeatedRequestGetsTheFirstResponseEvenAfterALaterDeposit() {
        TestUser ayse = newUser("ayse");
        String key = newKey();
        ApiResponse first = deposit(ayse, key, "100.00");
        assertThat(first.status()).as(first.raw()).isEqualTo(201);
        deposit(ayse, newKey(), "30.00");

        ApiResponse repeated = deposit(ayse, key, "100.00");

        assertThat(repeated.status()).isEqualTo(201);
        assertThat(repeated.raw()).isEqualTo(first.raw());
        assertThat(balanceOf(ayse)).isEqualByComparingTo("130.00");
        assertThat(countRows("ledger_entries")).isEqualTo(2);
    }

    @Test
    void amountWithAndWithoutDecimalsIsTheSameRequest() {
        TestUser ayse = newUser("ayse");
        String key = newKey();

        ApiResponse first = deposit(ayse, key, "100");
        ApiResponse repeated = deposit(ayse, key, "100.00");

        assertThat(first.status()).as(first.raw()).isEqualTo(201);
        assertThat(repeated.status()).as(repeated.raw()).isEqualTo(201);
        assertThat(repeated.raw()).isEqualTo(first.raw());
        assertThat(balanceOf(ayse)).isEqualByComparingTo("100.00");
    }

    @Test
    void sameKeyWithDifferentAmountIsAConflict() {
        TestUser ayse = newUser("ayse");
        String key = newKey();
        deposit(ayse, key, "100.00");

        assertError(deposit(ayse, key, "200.00"), 409, "IDEMPOTENCY_KEY_CONFLICT");

        assertThat(balanceOf(ayse)).isEqualByComparingTo("100.00");
        assertThat(countRows("ledger_entries")).isEqualTo(1);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
        "", "   ", "two words", "dot.is.not.allowed",
        "12345678901234567890123456789012345678901234567890123456789012345" // 65 characters
    })
    void missingOrInvalidKeyIsRejected(String key) {
        TestUser ayse = newUser("ayse");

        assertError(deposit(ayse, key, "100.00"), 400, "IDEMPOTENCY_KEY_INVALID");

        assertThat(balanceOf(ayse)).isEqualByComparingTo("0.00");
        assertThat(countRows("ledger_entries")).isZero();
    }

    @Test
    void longestKeyWithEveryAllowedCharacterTypeIsAccepted() {
        TestUser ayse = newUser("ayse");
        String key = "aZ0-_" + "x".repeat(59);
        assertThat(key).hasSize(64);

        ApiResponse response = deposit(ayse, key, "100.00");

        assertThat(response.status()).as(response.raw()).isEqualTo(201);
    }

    @Test
    void twoUsersCanUseTheSameKey() {
        TestUser ayse = newUser("ayse");
        TestUser mehmet = newUser("mehmet");
        String key = newKey();

        assertThat(deposit(ayse, key, "100.00").status()).isEqualTo(201);
        assertThat(deposit(mehmet, key, "70.00").status()).isEqualTo(201);

        assertThat(balanceOf(ayse)).isEqualByComparingTo("100.00");
        assertThat(balanceOf(mehmet)).isEqualByComparingTo("70.00");
    }

    @Test
    void failedRequestDoesNotUseUpTheKey() {
        TestUser ayse = newUser("ayse");
        String key = newKey();

        assertError(deposit(ayse, key, "0"), 400, "VALIDATION_ERROR");
        ApiResponse corrected = deposit(ayse, key, "100.00");

        assertThat(corrected.status()).as(corrected.raw()).isEqualTo(201);
        assertThat(balanceOf(ayse)).isEqualByComparingTo("100.00");
    }

    @Test
    void concurrentCopiesOfOneRequestDepositOnce() throws Exception {
        TestUser ayse = newUser("ayse");
        String key = newKey();

        List<ApiResponse> responses = runAtTheSameTime(
                Collections.nCopies(10, () -> deposit(ayse, key, "100.00")));

        String firstBody = responses.getFirst().raw();
        assertThat(responses).allSatisfy(r -> {
            assertThat(r.status()).as(r.raw()).isEqualTo(201);
            assertThat(r.raw()).isEqualTo(firstBody);
        });
        assertThat(balanceOf(ayse)).isEqualByComparingTo("100.00");
        assertThat(countRows("ledger_entries")).isEqualTo(1);
    }
}
