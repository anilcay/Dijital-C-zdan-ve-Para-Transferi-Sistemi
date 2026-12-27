package com.anilcay.wallet.wallet;

import static com.anilcay.wallet.support.ErrorAssertions.assertError;
import static com.anilcay.wallet.support.ErrorAssertions.assertValidationError;
import static org.assertj.core.api.Assertions.assertThat;

import com.anilcay.wallet.support.ApiResponse;
import com.anilcay.wallet.support.IntegrationTest;
import com.anilcay.wallet.support.TestUser;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DepositTest extends IntegrationTest {

    @Test
    void depositReturnsTheNewTransaction() {
        clock.setInstant(Instant.parse("2026-12-27T09:30:00.123456789Z"));
        TestUser ayse = newUser("ayse");

        ApiResponse response = deposit(ayse, newKey(), "250.00");

        assertThat(response.status()).as(response.raw()).isEqualTo(201);
        assertThat(response.body().size()).isEqualTo(7);
        long entryId = jdbc.queryForObject("SELECT id FROM ledger_entries", Long.class);
        assertThat(response.body().required("id").asLong()).isEqualTo(entryId);
        assertThat(response.text("type")).isEqualTo("DEPOSIT");
        assertThat(response.raw()).contains("\"amount\":250.00", "\"balanceAfter\":250.00");
        assertThat(response.body().required("counterpartyWalletNumber").isNull()).isTrue();
        assertThat(response.body().required("transferId").isNull()).isTrue();
        assertThat(response.text("createdAt")).as("cut to microseconds").isEqualTo("2026-12-27T09:30:00.123456Z");
    }

    @Test
    void everyDepositAddsOneLedgerEntry() {
        TestUser ayse = newUser("ayse");

        deposit(ayse, newKey(), "100.00");
        ApiResponse second = deposit(ayse, newKey(), "50.25");

        assertThat(second.decimal("amount")).isEqualByComparingTo("50.25");
        assertThat(second.decimal("balanceAfter")).isEqualByComparingTo("150.25");
        assertThat(balanceOf(ayse)).isEqualByComparingTo("150.25");
        assertThat(countRows("ledger_entries")).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.01", "999999999999.99"})
    void smallestAndLargestAmountsAreAccepted(String amount) {
        TestUser ayse = newUser("ayse");

        ApiResponse response = deposit(ayse, newKey(), amount);

        assertThat(response.status()).as(response.raw()).isEqualTo(201);
        assertThat(balanceOf(ayse)).isEqualByComparingTo(amount);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "10.001", "10.000", "null", "1000000000000", "1e2147483647", "\"abc\"", "\"10\""})
    void invalidAmountChangesNothing(String amount) {
        TestUser ayse = newUserWithBalance("ayse", "100.00");

        ApiResponse response = deposit(ayse, newKey(), amount);

        assertValidationError(response, "amount");
        assertOnlyTheFirstDepositExists(ayse);
    }

    @Test
    void missingAmountChangesNothing() {
        TestUser ayse = newUserWithBalance("ayse", "100.00");

        ApiResponse response = post("/api/wallets/" + ayse.walletNumber() + "/deposits", ayse.token(), newKey(), "{}");

        assertValidationError(response, "amount");
        assertOnlyTheFirstDepositExists(ayse);
    }

    @Test
    void depositNeedsAToken() {
        TestUser ayse = newUserWithBalance("ayse", "100.00");

        ApiResponse response = post("/api/wallets/" + ayse.walletNumber() + "/deposits", null, newKey(),
                "{\"amount\":10.00}");

        assertError(response, 401, "UNAUTHORIZED");
        assertOnlyTheFirstDepositExists(ayse);
    }

    @Test
    void concurrentDepositsLoseNoMoney() throws Exception {
        TestUser ayse = newUser("ayse");
        List<Callable<ApiResponse>> calls = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            calls.add(() -> deposit(ayse, newKey(), "10.00"));
        }

        List<ApiResponse> responses = runAtTheSameTime(calls);

        assertThat(responses).allSatisfy(r -> assertThat(r.status()).as(r.raw()).isEqualTo(201));
        assertThat(balanceOf(ayse)).isEqualByComparingTo("200.00");
        assertThat(countRows("ledger_entries")).isEqualTo(20);
    }

    /** Each case fails at a different write of the same deposit. */
    @ParameterizedTest
    @ValueSource(strings = {"INSERT ON ledger_entries", "UPDATE ON idempotency_keys", "UPDATE ON wallets"})
    void databaseErrorRollsBackTheWholeDeposit(String failingStatement) {
        TestUser ayse = newUserWithBalance("ayse", "100.00");
        String key = newKey();

        ApiResponse response;
        try {
            jdbc.execute("""
                    CREATE FUNCTION fail_on_purpose() RETURNS trigger LANGUAGE plpgsql AS
                    $$ BEGIN RAISE EXCEPTION 'forced failure'; END $$
                    """);
            jdbc.execute("CREATE TRIGGER fail_on_purpose BEFORE " + failingStatement
                    + " FOR EACH ROW EXECUTE FUNCTION fail_on_purpose()");
            response = deposit(ayse, key, "50.00");
        } finally {
            // CASCADE also drops the trigger.
            jdbc.execute("DROP FUNCTION IF EXISTS fail_on_purpose() CASCADE");
        }

        assertError(response, 500, "INTERNAL_ERROR");
        assertThat(response.raw().toLowerCase(Locale.ROOT)).doesNotContain(
                "ledger_entries", "idempotency_keys", "insert", "update", "sql", "constraint",
                "exception", "trace", "forced failure", "fail_on_purpose");
        assertOnlyTheFirstDepositExists(ayse);

        // The failed request did not use up its key.
        assertThat(deposit(ayse, key, "50.00").status()).isEqualTo(201);
        assertThat(balanceOf(ayse)).isEqualByComparingTo("150.00");
    }

    private void assertOnlyTheFirstDepositExists(TestUser user) {
        assertThat(balanceOf(user)).isEqualByComparingTo("100.00");
        assertThat(countRows("ledger_entries")).isEqualTo(1);
        assertThat(countRows("idempotency_keys")).isEqualTo(1);
    }
}
