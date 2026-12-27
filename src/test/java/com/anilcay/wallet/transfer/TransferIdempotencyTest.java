package com.anilcay.wallet.transfer;

import static com.anilcay.wallet.support.ErrorAssertions.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.anilcay.wallet.support.ApiResponse;
import com.anilcay.wallet.support.IntegrationTest;
import com.anilcay.wallet.support.TestUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TransferIdempotencyTest extends IntegrationTest {

    private TestUser ayse;
    private TestUser mehmet;

    @BeforeEach
    void createUsers() {
        ayse = newUserWithBalance("ayse", "100.00");
        mehmet = newUser("mehmet");
    }

    @Test
    void repeatedRequestGetsTheFirstResponseEvenAfterLaterTransfers() {
        String key = newKey();
        ApiResponse first = transfer(ayse, mehmet.walletNumber(), key, "40.00");
        assertThat(first.status()).as(first.raw()).isEqualTo(201);
        transfer(ayse, mehmet.walletNumber(), newKey(), "5.00");
        transfer(mehmet, ayse.walletNumber(), newKey(), "1.00");

        ApiResponse repeated = transfer(ayse, mehmet.walletNumber(), key, "40.00");

        assertThat(repeated.status()).as(repeated.raw()).isEqualTo(201);
        assertThat(repeated.raw()).isEqualTo(first.raw());
        assertThat(balanceOf(ayse)).isEqualByComparingTo("56.00");
        assertThat(balanceOf(mehmet)).isEqualByComparingTo("44.00");
        assertThat(countRows("transfers")).isEqualTo(3);
    }

    @Test
    void amountWithAndWithoutDecimalsIsTheSameRequest() {
        String key = newKey();
        ApiResponse first = transfer(ayse, mehmet.walletNumber(), key, "40");

        ApiResponse repeated = transfer(ayse, mehmet.walletNumber(), key, "40.00");

        assertThat(first.status()).as(first.raw()).isEqualTo(201);
        assertThat(repeated.status()).as(repeated.raw()).isEqualTo(201);
        assertThat(repeated.raw()).isEqualTo(first.raw());
        assertThat(countRows("transfers")).isEqualTo(1);
    }

    @Test
    void sameKeyWithDifferentAmountOrReceiverIsAConflict() {
        TestUser zeynep = newUser("zeynep");
        String key = newKey();
        transfer(ayse, mehmet.walletNumber(), key, "40.00");

        ApiResponse otherAmount = transfer(ayse, mehmet.walletNumber(), key, "41.00");
        ApiResponse otherReceiver = transfer(ayse, zeynep.walletNumber(), key, "40.00");

        assertError(otherAmount, 409, "IDEMPOTENCY_KEY_CONFLICT");
        assertError(otherReceiver, 409, "IDEMPOTENCY_KEY_CONFLICT");
        assertThat(balanceOf(ayse)).isEqualByComparingTo("60.00");
        assertThat(balanceOf(zeynep)).isEqualByComparingTo("0.00");
        assertThat(countRows("transfers")).isEqualTo(1);
    }

    @Test
    void depositAndTransferCannotShareAKey() {
        String depositKey = newKey();
        String transferKey = newKey();
        deposit(ayse, depositKey, "10.00");
        transfer(ayse, mehmet.walletNumber(), transferKey, "10.00");

        assertError(transfer(ayse, mehmet.walletNumber(), depositKey, "10.00"), 409, "IDEMPOTENCY_KEY_CONFLICT");
        assertError(deposit(ayse, transferKey, "10.00"), 409, "IDEMPOTENCY_KEY_CONFLICT");

        assertThat(balanceOf(ayse)).isEqualByComparingTo("100.00");
        assertThat(countRows("transfers")).isEqualTo(1);
    }

    @Test
    void transferNeedsAKey() {
        assertError(transfer(ayse, mehmet.walletNumber(), null, "10.00"), 400, "IDEMPOTENCY_KEY_INVALID");

        assertThat(balanceOf(ayse)).isEqualByComparingTo("100.00");
        assertThat(countRows("transfers")).isZero();
    }

    @Test
    void failedTransferDoesNotUseUpTheKey() {
        String key = newKey();
        assertError(transfer(ayse, mehmet.walletNumber(), key, "150.00"), 422, "INSUFFICIENT_BALANCE");
        deposit(ayse, newKey(), "50.00");

        ApiResponse secondTry = transfer(ayse, mehmet.walletNumber(), key, "150.00");

        assertThat(secondTry.status()).as(secondTry.raw()).isEqualTo(201);
        assertThat(balanceOf(ayse)).isEqualByComparingTo("0.00");
        assertThat(balanceOf(mehmet)).isEqualByComparingTo("150.00");
    }
}
