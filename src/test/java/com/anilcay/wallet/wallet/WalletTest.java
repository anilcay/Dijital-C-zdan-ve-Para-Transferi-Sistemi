package com.anilcay.wallet.wallet;

import static com.anilcay.wallet.support.ErrorAssertions.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.anilcay.wallet.support.ApiResponse;
import com.anilcay.wallet.support.IntegrationTest;
import com.anilcay.wallet.support.TestUser;
import org.junit.jupiter.api.Test;

class WalletTest extends IntegrationTest {

    private static final String UNKNOWN_WALLET = "999999999999";

    @Test
    void ownerSeesWallet() {
        TestUser ayse = newUserWithBalance("ayse", "250.00");

        ApiResponse response = get("/api/wallets/" + ayse.walletNumber(), ayse.token());

        assertThat(response.status()).as(response.raw()).isEqualTo(200);
        assertThat(response.body().size()).isEqualTo(3);
        assertThat(response.text("walletNumber")).isEqualTo(ayse.walletNumber());
        assertThat(response.raw()).contains("\"balance\":250.00");
        assertThat(response.text("currency")).isEqualTo("TRY");
    }

    @Test
    void anotherUsersWalletLooksLikeAMissingWallet() {
        TestUser ayse = newUserWithBalance("ayse", "250.00");
        TestUser mehmet = newUser("mehmet");

        ApiResponse someoneElses = get("/api/wallets/" + ayse.walletNumber(), mehmet.token());
        ApiResponse missing = get("/api/wallets/" + UNKNOWN_WALLET, mehmet.token());

        assertError(someoneElses, 404, "WALLET_NOT_FOUND");
        assertError(missing, 404, "WALLET_NOT_FOUND");
        assertThat(someoneElses.text("detail")).isEqualTo(missing.text("detail"));
    }

    @Test
    void depositToAnotherUsersOrMissingWalletChangesNothing() {
        TestUser ayse = newUserWithBalance("ayse", "250.00");
        TestUser mehmet = newUser("mehmet");

        ApiResponse someoneElses = depositAs(mehmet, ayse.walletNumber());
        ApiResponse missing = depositAs(mehmet, UNKNOWN_WALLET);

        assertError(someoneElses, 404, "WALLET_NOT_FOUND");
        assertError(missing, 404, "WALLET_NOT_FOUND");
        assertThat(someoneElses.text("detail")).isEqualTo(missing.text("detail"));
        assertThat(balanceOf(ayse)).isEqualByComparingTo("250.00");
        assertThat(balanceOf(mehmet)).isEqualByComparingTo("0.00");
        assertThat(countRows("ledger_entries")).as("only Ayse's first deposit").isEqualTo(1);
        assertThat(countRows("idempotency_keys")).as("only Ayse's first deposit").isEqualTo(1);
    }

    private ApiResponse depositAs(TestUser user, String walletNumber) {
        return post("/api/wallets/" + walletNumber + "/deposits", user.token(), newKey(), "{\"amount\":10.00}");
    }
}
