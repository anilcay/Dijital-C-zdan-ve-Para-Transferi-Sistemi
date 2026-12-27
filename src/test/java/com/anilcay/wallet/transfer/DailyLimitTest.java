package com.anilcay.wallet.transfer;

import static com.anilcay.wallet.support.ErrorAssertions.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.anilcay.wallet.support.ApiResponse;
import com.anilcay.wallet.support.IntegrationTest;
import com.anilcay.wallet.support.TestUser;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The limit is 10,000.00 TRY per day; a day starts at 00:00 in Istanbul, which is 21:00 UTC. */
class DailyLimitTest extends IntegrationTest {

    @BeforeEach
    void stopTheClock() {
        clock.setInstant(Instant.parse("2026-12-27T09:30:00Z"));
    }

    @Test
    void exactlyTheLimitIsAllowedAndOneCentMoreIsNot() {
        TestUser ayse = newUserWithBalance("ayse", "20000.00");
        TestUser mehmet = newUser("mehmet");

        assertCreated(transfer(ayse, mehmet.walletNumber(), newKey(), "4000.00"));
        assertLimitExceeded(transfer(ayse, mehmet.walletNumber(), newKey(), "6000.01"));
        assertCreated(transfer(ayse, mehmet.walletNumber(), newKey(), "6000.00"));
        assertLimitExceeded(transfer(ayse, mehmet.walletNumber(), newKey(), "0.01"));

        assertThat(balanceOf(ayse)).isEqualByComparingTo("10000.00");
        assertThat(balanceOf(mehmet)).isEqualByComparingTo("10000.00");
        assertThat(countRows("transfers")).isEqualTo(2);
    }

    @Test
    void singleTransferAboveTheLimitIsRejected() {
        TestUser ayse = newUserWithBalance("ayse", "20000.00");
        TestUser mehmet = newUser("mehmet");

        assertLimitExceeded(transfer(ayse, mehmet.walletNumber(), newKey(), "10000.01"));

        assertThat(balanceOf(ayse)).isEqualByComparingTo("20000.00");
        assertThat(countRows("transfers")).isZero();
    }

    @Test
    void depositsAndReceivedMoneyDoNotCount() {
        TestUser ayse = newUserWithBalance("ayse", "10000.00");
        TestUser mehmet = newUserWithBalance("mehmet", "15000.00");

        assertCreated(transfer(ayse, mehmet.walletNumber(), newKey(), "10000.00"));

        // Mehmet deposited 15,000 and received 10,000 today, but has not sent anything yet.
        assertCreated(transfer(mehmet, ayse.walletNumber(), newKey(), "10000.00"));
    }

    @Test
    void balanceErrorWinsWhenBothRulesAreBroken() {
        TestUser ayse = newUserWithBalance("ayse", "5.00");
        TestUser mehmet = newUser("mehmet");

        ApiResponse response = transfer(ayse, mehmet.walletNumber(), newKey(), "10000.01");

        assertError(response, 422, "INSUFFICIENT_BALANCE");
    }

    @Test
    void limitResetsAtMidnightInIstanbul() {
        clock.setInstant(Instant.parse("2026-12-27T20:59:59Z"));
        TestUser ayse = newUserWithBalance("ayse", "30000.00");
        TestUser mehmet = newUser("mehmet");
        assertCreated(transfer(ayse, mehmet.walletNumber(), newKey(), "10000.00"));
        assertLimitExceeded(transfer(ayse, mehmet.walletNumber(), newKey(), "0.01"));

        clock.setInstant(Instant.parse("2026-12-27T21:00:00Z"));

        assertCreated(transfer(ayse, mehmet.walletNumber(), newKey(), "10000.00"));
        assertLimitExceeded(transfer(ayse, mehmet.walletNumber(), newKey(), "0.01"));
    }

    @Test
    void limitDoesNotResetAtMidnightInUtc() {
        clock.setInstant(Instant.parse("2026-12-27T23:59:59Z"));
        TestUser ayse = newUserWithBalance("ayse", "30000.00");
        TestUser mehmet = newUser("mehmet");
        assertCreated(transfer(ayse, mehmet.walletNumber(), newKey(), "10000.00"));

        clock.setInstant(Instant.parse("2026-12-28T00:00:00Z"));

        assertLimitExceeded(transfer(ayse, mehmet.walletNumber(), newKey(), "0.01"));
    }

    @Test
    void repeatingAnOldRequestStillWorksWhenTheLimitIsUsedUp() {
        TestUser ayse = newUserWithBalance("ayse", "20000.00");
        TestUser mehmet = newUser("mehmet");
        String key = newKey();
        ApiResponse first = transfer(ayse, mehmet.walletNumber(), key, "10000.00");
        assertCreated(first);

        ApiResponse repeated = transfer(ayse, mehmet.walletNumber(), key, "10000.00");

        assertCreated(repeated);
        assertThat(repeated.raw()).isEqualTo(first.raw());
        assertThat(balanceOf(ayse)).isEqualByComparingTo("10000.00");
    }

    private static void assertCreated(ApiResponse response) {
        assertThat(response.status()).as(response.raw()).isEqualTo(201);
    }

    private static void assertLimitExceeded(ApiResponse response) {
        assertError(response, 422, "DAILY_LIMIT_EXCEEDED");
    }
}
