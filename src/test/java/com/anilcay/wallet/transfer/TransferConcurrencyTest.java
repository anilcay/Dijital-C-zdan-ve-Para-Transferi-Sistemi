package com.anilcay.wallet.transfer;

import static com.anilcay.wallet.support.ErrorAssertions.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.anilcay.wallet.support.ApiResponse;
import com.anilcay.wallet.support.IntegrationTest;
import com.anilcay.wallet.support.TestUser;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TransferConcurrencyTest extends IntegrationTest {

    /** A fixed time, so the daily limit cannot reset in the middle of a test. */
    @BeforeEach
    void stopTheClock() {
        clock.setInstant(Instant.parse("2026-12-27T09:30:00Z"));
    }

    @Test
    void balanceIsNeverSpentTwice() throws Exception {
        TestUser ayse = newUserWithBalance("ayse", "100.00");
        TestUser mehmet = newUser("mehmet");
        List<Callable<ApiResponse>> calls = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            calls.add(() -> transfer(ayse, mehmet.walletNumber(), newKey(), "10.00"));
        }

        List<ApiResponse> responses = runAtTheSameTime(calls);

        assertThat(withStatus(responses, 201)).as("responses: %s", responses).hasSize(10);
        assertThat(withStatus(responses, 422)).as("responses: %s", responses).hasSize(10)
                .allSatisfy(r -> assertError(r, 422, "INSUFFICIENT_BALANCE"));
        assertThat(balanceOf(ayse)).isEqualByComparingTo("0.00");
        assertThat(balanceOf(mehmet)).isEqualByComparingTo("100.00");
        assertThat(countRows("transfers")).isEqualTo(10);
    }

    @Test
    void transfersInOppositeDirectionsDoNotDeadlock() throws Exception {
        TestUser ayse = newUserWithBalance("ayse", "1000.00");
        TestUser mehmet = newUserWithBalance("mehmet", "1000.00");
        List<Callable<ApiResponse>> calls = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            calls.add(() -> transfer(ayse, mehmet.walletNumber(), newKey(), "3.00"));
            calls.add(() -> transfer(mehmet, ayse.walletNumber(), newKey(), "1.50"));
        }

        assertAllCreated(runAtTheSameTime(calls));

        // Ayse: 1000 - 50 x 3.00 + 50 x 1.50. The total is still 2000.
        assertThat(balanceOf(ayse)).isEqualByComparingTo("925.00");
        assertThat(balanceOf(mehmet)).isEqualByComparingTo("1075.00");
        assertThat(countRows("transfers")).isEqualTo(100);
    }

    @Test
    void transfersInARingDoNotDeadlock() throws Exception {
        TestUser ayse = newUserWithBalance("ayse", "500.00");
        TestUser mehmet = newUserWithBalance("mehmet", "500.00");
        TestUser zeynep = newUserWithBalance("zeynep", "500.00");
        List<Callable<ApiResponse>> calls = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            calls.add(() -> transfer(ayse, mehmet.walletNumber(), newKey(), "1.00"));
            calls.add(() -> transfer(mehmet, zeynep.walletNumber(), newKey(), "2.00"));
            calls.add(() -> transfer(zeynep, ayse.walletNumber(), newKey(), "3.00"));
        }

        assertAllCreated(runAtTheSameTime(calls));

        // The total is still 1500.
        assertThat(balanceOf(ayse)).isEqualByComparingTo("540.00");
        assertThat(balanceOf(mehmet)).isEqualByComparingTo("480.00");
        assertThat(balanceOf(zeynep)).isEqualByComparingTo("480.00");
        assertThat(countRows("transfers")).isEqualTo(60);
    }

    @Test
    void copiesOfOneRequestTransferOnce() throws Exception {
        TestUser ayse = newUserWithBalance("ayse", "100.00");
        TestUser mehmet = newUser("mehmet");
        String key = newKey();

        List<ApiResponse> responses = runAtTheSameTime(
                Collections.nCopies(20, () -> transfer(ayse, mehmet.walletNumber(), key, "10.00")));

        assertAllCreated(responses);
        assertThat(responses).extracting(ApiResponse::raw).containsOnly(responses.getFirst().raw());
        assertThat(balanceOf(ayse)).isEqualByComparingTo("90.00");
        assertThat(balanceOf(mehmet)).isEqualByComparingTo("10.00");
        assertThat(countRows("transfers")).isEqualTo(1);
    }

    @Test
    void sameKeyWithTwoDifferentAmountsTransfersOnlyOneOfThem() throws Exception {
        TestUser ayse = newUserWithBalance("ayse", "100.00");
        TestUser mehmet = newUser("mehmet");
        String key = newKey();
        List<Callable<ApiResponse>> calls = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            calls.add(() -> transfer(ayse, mehmet.walletNumber(), key, "10.00"));
            calls.add(() -> transfer(ayse, mehmet.walletNumber(), key, "20.00"));
        }

        List<ApiResponse> responses = runAtTheSameTime(calls);

        // Whichever amount came first wins: its 10 copies succeed, the other 10 are conflicts.
        List<ApiResponse> created = withStatus(responses, 201);
        assertThat(created).as("responses: %s", responses).hasSize(10);
        assertThat(created).extracting(ApiResponse::raw).containsOnly(created.getFirst().raw());
        assertThat(withStatus(responses, 409)).as("responses: %s", responses).hasSize(10)
                .allSatisfy(r -> assertError(r, 409, "IDEMPOTENCY_KEY_CONFLICT"));
        assertThat(countRows("transfers")).isEqualTo(1);
        assertThat(balanceOf(ayse)).isEqualByComparingTo(created.getFirst().decimal("balanceAfter"));
    }

    @Test
    void dailyLimitCannotBeExceededBySimultaneousTransfers() throws Exception {
        TestUser ayse = newUserWithBalance("ayse", "20000.00");
        TestUser mehmet = newUser("mehmet");
        List<Callable<ApiResponse>> calls = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            calls.add(() -> transfer(ayse, mehmet.walletNumber(), newKey(), "1000.00"));
        }

        List<ApiResponse> responses = runAtTheSameTime(calls);

        assertThat(withStatus(responses, 201)).as("responses: %s", responses).hasSize(10);
        assertThat(withStatus(responses, 422)).as("responses: %s", responses).hasSize(10)
                .allSatisfy(r -> assertError(r, 422, "DAILY_LIMIT_EXCEEDED"));
        assertThat(balanceOf(ayse)).isEqualByComparingTo("10000.00");
        assertThat(balanceOf(mehmet)).isEqualByComparingTo("10000.00");
        assertThat(countRows("transfers")).isEqualTo(10);
    }

    @Test
    void depositsAndTransfersOnOneWalletLoseNoMoney() throws Exception {
        TestUser ayse = newUserWithBalance("ayse", "100.00");
        TestUser mehmet = newUserWithBalance("mehmet", "100.00");
        List<Callable<ApiResponse>> calls = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            calls.add(() -> deposit(ayse, newKey(), "10.00"));
            calls.add(() -> transfer(ayse, mehmet.walletNumber(), newKey(), "5.00"));
            calls.add(() -> transfer(mehmet, ayse.walletNumber(), newKey(), "2.00"));
        }

        assertAllCreated(runAtTheSameTime(calls));

        // Ayse: 100 + 10 x 10.00 - 10 x 5.00 + 10 x 2.00.
        assertThat(balanceOf(ayse)).isEqualByComparingTo("170.00");
        assertThat(balanceOf(mehmet)).isEqualByComparingTo("130.00");
    }

    private static List<ApiResponse> withStatus(List<ApiResponse> responses, int status) {
        return responses.stream().filter(r -> r.status() == status).toList();
    }

    private static void assertAllCreated(List<ApiResponse> responses) {
        assertThat(responses).allSatisfy(r -> assertThat(r.status()).as(r.raw()).isEqualTo(201));
    }
}
