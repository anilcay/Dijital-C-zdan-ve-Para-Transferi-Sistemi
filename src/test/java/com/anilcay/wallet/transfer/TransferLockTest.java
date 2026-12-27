package com.anilcay.wallet.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import com.anilcay.wallet.support.ApiResponse;
import com.anilcay.wallet.support.IntegrationTest;
import com.anilcay.wallet.support.TestUser;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The test itself holds a lock in the database, so a request stops at a known point. */
class TransferLockTest extends IntegrationTest {

    @Autowired
    private DataSource dataSource;

    @Test
    void transferThatWaitedOverMidnightBelongsToTheNewDay() throws Exception {
        clock.setInstant(Instant.parse("2026-12-27T20:59:59Z")); // one second before midnight in Istanbul
        TestUser ayse = newUserWithBalance("ayse", "20000.00");
        TestUser mehmet = newUser("mehmet");
        assertThat(transfer(ayse, mehmet.walletNumber(), newKey(), "10000.00").status()).isEqualTo(201);

        CompletableFuture<ApiResponse> waiting;
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            execute(connection, "SELECT id FROM wallets WHERE wallet_number = ? FOR UPDATE", ayse.walletNumber());
            waiting = CompletableFuture.supplyAsync(
                    () -> transfer(ayse, mehmet.walletNumber(), newKey(), "10.00"));
            waitUntilARequestIsBlocked();
            clock.setInstant(Instant.parse("2026-12-27T21:00:00Z"));
            connection.rollback();
        }

        ApiResponse response = waiting.get(30, TimeUnit.SECONDS);
        assertThat(response.status()).as(response.raw()).isEqualTo(201);
        assertThat(response.text("createdAt")).isEqualTo("2026-12-27T21:00:00Z");
    }

    @Test
    void copyIsCarriedOutWhenTheRequestItWaitedForIsRolledBack() throws Exception {
        TestUser ayse = newUserWithBalance("ayse", "100.00");
        TestUser mehmet = newUser("mehmet");
        String key = newKey();

        CompletableFuture<ApiResponse> copy;
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            // Plays the first request: it has reserved the key but not finished.
            execute(connection, """
                    INSERT INTO idempotency_keys (user_id, idempotency_key, request_summary, created_at)
                    SELECT user_id, ?, 'first request', now() FROM wallets WHERE wallet_number = ?
                    """, key, ayse.walletNumber());
            copy = CompletableFuture.supplyAsync(() -> transfer(ayse, mehmet.walletNumber(), key, "10.00"));
            waitUntilARequestIsBlocked();
            connection.rollback();
        }

        ApiResponse response = copy.get(30, TimeUnit.SECONDS);
        assertThat(response.status()).as(response.raw()).isEqualTo(201);
        assertThat(balanceOf(ayse)).isEqualByComparingTo("90.00");
        assertThat(countRows("transfers")).isEqualTo(1);
    }

    private static void execute(Connection connection, String sql, String... values) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setString(i + 1, values[i]);
            }
            statement.execute();
        }
    }

    private void waitUntilARequestIsBlocked() throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            Integer blocked = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM pg_stat_activity
                    WHERE datname = current_database() AND wait_event_type = 'Lock'
                    """, Integer.class);
            if (blocked > 0) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("no request is waiting for a lock");
    }
}
