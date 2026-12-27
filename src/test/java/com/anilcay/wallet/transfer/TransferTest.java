package com.anilcay.wallet.transfer;

import static com.anilcay.wallet.support.ErrorAssertions.assertError;
import static com.anilcay.wallet.support.ErrorAssertions.assertValidationError;
import static org.assertj.core.api.Assertions.assertThat;

import com.anilcay.wallet.support.ApiResponse;
import com.anilcay.wallet.support.IntegrationTest;
import com.anilcay.wallet.support.TestUser;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TransferTest extends IntegrationTest {

    private TestUser ayse;
    private TestUser mehmet;

    @BeforeEach
    void createUsers() {
        clock.setInstant(Instant.parse("2026-12-27T09:30:00.123456Z"));
        ayse = newUserWithBalance("ayse", "100.00");
        mehmet = newUserWithBalance("mehmet", "777.77");
    }

    @Test
    void transferReturnsTheSendersTransaction() {
        ApiResponse response = transfer(ayse, mehmet.walletNumber(), newKey(), "40.00");

        assertThat(response.status()).as(response.raw()).isEqualTo(201);
        assertThat(response.body().size()).isEqualTo(7);
        Map<String, Object> entry = entryOfType("TRANSFER_OUT");
        assertThat(response.body().required("id").asLong()).isEqualTo(entry.get("id"));
        assertThat(response.body().required("transferId").asLong()).isEqualTo(entry.get("transfer_id"));
        assertThat(response.text("type")).isEqualTo("TRANSFER_OUT");
        assertThat(response.raw()).contains("\"amount\":-40.00", "\"balanceAfter\":60.00");
        assertThat(response.text("counterpartyWalletNumber")).isEqualTo(mehmet.walletNumber());
        assertThat(response.text("createdAt")).isEqualTo("2026-12-27T09:30:00.123456Z");
        assertThat(response.raw()).as("receiver's balance stays private").doesNotContain("777.77", "817.77");
    }

    @Test
    void transferMovesMoneyAndWritesTwoEntries() {
        transfer(ayse, mehmet.walletNumber(), newKey(), "40.00");

        assertThat(balanceOf(ayse)).isEqualByComparingTo("60.00");
        assertThat(balanceOf(mehmet)).isEqualByComparingTo("817.77");
        assertThat(countRows("transfers")).isEqualTo(1);
        assertThat(countRows("ledger_entries")).as("2 deposits + 2 transfer entries").isEqualTo(4);

        Map<String, Object> transfer = jdbc.queryForMap("SELECT * FROM transfers");
        Map<String, Object> out = entryOfType("TRANSFER_OUT");
        Map<String, Object> in = entryOfType("TRANSFER_IN");
        assertThat(transfer.get("amount")).isEqualTo(new BigDecimal("40.00"));
        assertThat(out.get("amount")).isEqualTo(new BigDecimal("-40.00"));
        assertThat(in.get("amount")).isEqualTo(new BigDecimal("40.00"));
        assertThat(out.get("wallet_id")).isEqualTo(transfer.get("sender_wallet_id"));
        assertThat(in.get("wallet_id")).isEqualTo(transfer.get("receiver_wallet_id"));
        assertThat(out.get("transfer_id")).isEqualTo(transfer.get("id"));
        assertThat(in.get("transfer_id")).isEqualTo(transfer.get("id"));
        assertThat(out.get("created_at")).isEqualTo(transfer.get("created_at"));
        assertThat(in.get("created_at")).isEqualTo(transfer.get("created_at"));
    }

    @Test
    void wholeBalanceCanBeSent() {
        ApiResponse response = transfer(ayse, mehmet.walletNumber(), newKey(), "100.00");

        assertThat(response.status()).as(response.raw()).isEqualTo(201);
        assertThat(balanceOf(ayse)).isEqualByComparingTo("0.00");
        assertThat(balanceOf(mehmet)).isEqualByComparingTo("877.77");
    }

    @Test
    void moreThanTheBalanceIsRejected() {
        ApiResponse response = transfer(ayse, mehmet.walletNumber(), newKey(), "100.01");

        assertError(response, 422, "INSUFFICIENT_BALANCE");
        assertNothingChanged();
    }

    @Test
    void transferToOwnWalletIsRejected() {
        assertError(transfer(ayse, ayse.walletNumber(), newKey(), "10.00"), 422, "SELF_TRANSFER");
        assertNothingChanged();
    }

    @Test
    void unknownReceiverIsRejected() {
        assertError(transfer(ayse, "999999999999", newKey(), "10.00"), 404, "RECEIVER_NOT_FOUND");
        assertNothingChanged();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "10.001", "10.000", "null", "1000000000000", "\"abc\"", "\"10\""})
    void invalidAmountIsRejected(String amount) {
        assertValidationError(transfer(ayse, mehmet.walletNumber(), newKey(), amount), "amount");
        assertNothingChanged();
    }

    /** Each value is raw JSON; the last one has the right digits but is a number, not a text. */
    @ParameterizedTest
    @ValueSource(strings = {
        "null", "\"\"", "\"12345678901\"", "\"1234567890123\"", "\"012345678901\"", "\"abcdefghijkl\"",
        "719305528841"
    })
    void invalidReceiverNumberIsRejected(String receiver) {
        ApiResponse response = post("/api/transfers", ayse.token(), newKey(),
                "{\"receiverWalletNumber\":" + receiver + ",\"amount\":10.00}");

        assertValidationError(response, "receiverWalletNumber");
        assertNothingChanged();
    }

    @Test
    void missingFieldsAreBothReported() {
        ApiResponse response = post("/api/transfers", ayse.token(), newKey(), "{}");

        assertValidationError(response, "receiverWalletNumber");
        assertValidationError(response, "amount");
        assertNothingChanged();
    }

    @Test
    void transferNeedsAToken() {
        ApiResponse response = post("/api/transfers", null, newKey(),
                "{\"receiverWalletNumber\":\"" + mehmet.walletNumber() + "\",\"amount\":10.00}");

        assertError(response, 401, "UNAUTHORIZED");
        assertNothingChanged();
    }

    /** The trigger fails only for the receiver's entry, in the middle of the transfer. */
    @Test
    void databaseErrorRollsBackTheWholeTransfer() {
        String key = newKey();

        ApiResponse response;
        try {
            jdbc.execute("""
                    CREATE FUNCTION fail_on_purpose() RETURNS trigger LANGUAGE plpgsql AS
                    $$ BEGIN RAISE EXCEPTION 'forced failure'; END $$
                    """);
            jdbc.execute("""
                    CREATE TRIGGER fail_on_purpose BEFORE INSERT ON ledger_entries
                    FOR EACH ROW WHEN (NEW.type = 'TRANSFER_IN') EXECUTE FUNCTION fail_on_purpose()
                    """);
            response = transfer(ayse, mehmet.walletNumber(), key, "40.00");
        } finally {
            // CASCADE also drops the trigger.
            jdbc.execute("DROP FUNCTION IF EXISTS fail_on_purpose() CASCADE");
        }

        assertError(response, 500, "INTERNAL_ERROR");
        assertThat(response.raw().toLowerCase(Locale.ROOT)).doesNotContain(
                "ledger_entries", "idempotency_keys", "transfer_in", "insert", "update", "sql", "constraint",
                "exception", "trace", "forced failure", "fail_on_purpose");
        assertNothingChanged();

        // The failed request did not use up its key.
        assertThat(transfer(ayse, mehmet.walletNumber(), key, "40.00").status()).isEqualTo(201);
        assertThat(balanceOf(ayse)).isEqualByComparingTo("60.00");
        assertThat(balanceOf(mehmet)).isEqualByComparingTo("817.77");
    }

    private Map<String, Object> entryOfType(String type) {
        return jdbc.queryForMap("SELECT * FROM ledger_entries WHERE type = ?", type);
    }

    /** Only the two deposits made in createUsers exist. */
    private void assertNothingChanged() {
        assertThat(balanceOf(ayse)).isEqualByComparingTo("100.00");
        assertThat(balanceOf(mehmet)).isEqualByComparingTo("777.77");
        assertThat(countRows("transfers")).isZero();
        assertThat(countRows("ledger_entries")).isEqualTo(2);
        assertThat(countRows("idempotency_keys")).isEqualTo(2);
    }
}
