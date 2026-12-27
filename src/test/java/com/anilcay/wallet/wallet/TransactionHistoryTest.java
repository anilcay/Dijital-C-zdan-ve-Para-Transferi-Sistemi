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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;

/** Most tests deposit 1, 2, 3... lira, so the amounts show which transactions came back. */
class TransactionHistoryTest extends IntegrationTest {

    private static final Instant NOON = Instant.parse("2026-12-15T09:00:00Z");

    // --- Content ---

    @Test
    void newWalletHasAnEmptyHistory() {
        TestUser ayse = newUser("ayse");

        ApiResponse response = history(ayse, "");

        assertThat(amounts(response)).isEmpty();
        assertPage(response, 0, 20, 0, 0);
    }

    @Test
    void bothSidesSeeTheirOwnEntryOfATransfer() {
        TestUser ayse = newUserWithBalance("ayse", "100.00");
        TestUser mehmet = newUser("mehmet");
        ApiResponse transfer = transfer(ayse, mehmet.walletNumber(), newKey(), "40.00");

        JsonNode sent = items(history(ayse, "")).get(0);
        JsonNode received = items(history(mehmet, "")).get(0);

        assertThat((Object) sent).as("same form as the transfer response").isEqualTo(transfer.body());
        assertThat(received.required("type").asString()).isEqualTo("TRANSFER_IN");
        assertThat(received.required("amount").decimalValue()).isEqualByComparingTo("40.00");
        assertThat(received.required("balanceAfter").decimalValue()).isEqualByComparingTo("40.00");
        assertThat(received.required("counterpartyWalletNumber").asString()).isEqualTo(ayse.walletNumber());
        assertThat(received.required("transferId").asLong())
                .isEqualTo(transfer.body().required("transferId").asLong());
        assertThat(received.required("createdAt").asString()).isEqualTo(transfer.text("createdAt"));
    }

    @Test
    void depositHasNoCounterparty() {
        TestUser ayse = newUser("ayse");
        ApiResponse deposit = deposit(ayse, newKey(), "100.00");

        JsonNode item = items(history(ayse, "")).get(0);

        assertThat((Object) item).as("same form as the deposit response").isEqualTo(deposit.body());
        assertThat(item.required("counterpartyWalletNumber").isNull()).isTrue();
        assertThat(item.required("transferId").isNull()).isTrue();
    }

    @Test
    void transfersOfOtherUsersNeverAppear() {
        TestUser ayse = newUserWithBalance("ayse", "1");
        TestUser mehmet = newUser("mehmet");
        TestUser zeynep = newUserWithBalance("zeynep", "100");
        transfer(zeynep, mehmet.walletNumber(), newKey(), "40");

        ApiResponse response = history(ayse, "");

        assertThat(amounts(response)).containsExactly(1);
        assertPage(response, 0, 20, 1, 1);
        assertThat(response.raw()).doesNotContain(mehmet.walletNumber(), zeynep.walletNumber());
    }

    // --- Access ---

    @Test
    void anotherUsersHistoryLooksLikeAMissingWallet() {
        TestUser ayse = newUserWithBalance("ayse", "100.00");
        TestUser mehmet = newUser("mehmet");

        ApiResponse someoneElses = get("/api/wallets/" + ayse.walletNumber() + "/transactions", mehmet.token());
        ApiResponse missing = get("/api/wallets/999999999999/transactions", mehmet.token());

        assertError(someoneElses, 404, "WALLET_NOT_FOUND");
        assertError(missing, 404, "WALLET_NOT_FOUND");
        assertThat(someoneElses.text("detail")).isEqualTo(missing.text("detail"));
    }

    @Test
    void historyNeedsAToken() {
        TestUser ayse = newUser("ayse");

        assertError(get("/api/wallets/" + ayse.walletNumber() + "/transactions", null), 401, "UNAUTHORIZED");
    }

    // --- Order and paging ---

    @Test
    void newestTransactionComesFirst() {
        clock.setInstant(NOON);
        TestUser ayse = newUser("ayse");
        deposit(ayse, newKey(), "1");
        clock.setInstant(NOON.plusSeconds(10));
        deposit(ayse, newKey(), "2");
        // Saved last but five seconds older: the time decides, not the id.
        clock.setInstant(NOON.plusSeconds(5));
        deposit(ayse, newKey(), "3");

        assertThat(amounts(history(ayse, ""))).containsExactly(2, 3, 1);
    }

    @Test
    void atTheSameTimeTheHigherIdComesFirst() {
        clock.setInstant(NOON);
        TestUser ayse = newUser("ayse");
        depositOneToN(ayse, 3);

        assertThat(amounts(history(ayse, ""))).containsExactly(3, 2, 1);
    }

    @Test
    void historyIsSplitIntoPages() {
        TestUser ayse = newUser("ayse");
        depositOneToN(ayse, 5);

        ApiResponse firstPage = history(ayse, "?page=0&size=2");
        ApiResponse lastPage = history(ayse, "?page=2&size=2");
        ApiResponse pastTheEnd = history(ayse, "?page=3&size=2");

        assertThat(amounts(firstPage)).containsExactly(5, 4);
        assertPage(firstPage, 0, 2, 5, 3);
        assertThat(amounts(lastPage)).containsExactly(1);
        assertPage(lastPage, 2, 2, 5, 3);
        assertThat(amounts(pastTheEnd)).isEmpty();
        assertPage(pastTheEnd, 3, 2, 5, 3);
    }

    @Test
    void veryLargePageNumberIsAnEmptyPage() {
        TestUser ayse = newUserWithBalance("ayse", "1");

        ApiResponse response = history(ayse, "?page=2147483647&size=100");

        assertThat(amounts(response)).isEmpty();
        assertPage(response, Integer.MAX_VALUE, 100, 1, 1);
    }

    @Test
    void pageHas20ItemsByDefaultAndAtMost100() {
        TestUser ayse = newUser("ayse");
        depositOneToN(ayse, 21);

        ApiResponse byDefault = history(ayse, "");
        ApiResponse largest = history(ayse, "?size=100");

        assertThat(amounts(byDefault)).hasSize(20).startsWith(21).endsWith(2);
        assertPage(byDefault, 0, 20, 21, 2);
        assertThat(amounts(largest)).hasSize(21);
        assertPage(largest, 0, 100, 21, 1);
    }

    // --- Dates ---

    /** 15 December in Istanbul is from 14 December 21:00 to 15 December 21:00 in UTC. */
    @ParameterizedTest
    @CsvSource({
        "?from=2026-12-15&to=2026-12-15, 3 2",
        "?from=2026-12-15,               4 3 2",
        "?to=2026-12-15,                 3 2 1",
        "?from=2026-12-14&to=2026-12-16, 4 3 2 1",
        "'',                             4 3 2 1"
    })
    void datesAreInclusiveIstanbulDays(String query, String expectedAmounts) {
        clock.setInstant(Instant.parse("2026-12-14T20:59:59.999999Z"));
        TestUser ayse = newUser("ayse");
        deposit(ayse, newKey(), "1");
        clock.setInstant(Instant.parse("2026-12-14T21:00:00Z"));
        deposit(ayse, newKey(), "2");
        clock.setInstant(Instant.parse("2026-12-15T20:59:59.999999Z"));
        ayse = loginAgain(ayse); // a token lives only 15 minutes
        deposit(ayse, newKey(), "3");
        clock.setInstant(Instant.parse("2026-12-15T21:00:00Z"));
        deposit(ayse, newKey(), "4");

        ApiResponse response = history(ayse, query);

        List<Integer> expected = new ArrayList<>();
        for (String amount : expectedAmounts.split(" ")) {
            expected.add(Integer.valueOf(amount));
        }
        assertThat(amounts(response)).isEqualTo(expected);
        assertPage(response, 0, 20, expected.size(), 1);
    }

    // --- Invalid parameters ---

    @ParameterizedTest
    @CsvSource({
        "page=-1,         page",
        "page=abc,        page",
        "size=0,          size",
        "size=101,        size",
        "size=abc,        size",
        "from=27.12.2026, from",
        "from=2026-02-30, from",
        "to=yesterday,    to"
    })
    void invalidParameterIsRejected(String query, String field) {
        TestUser ayse = newUser("ayse");

        ApiResponse response = get("/api/wallets/" + ayse.walletNumber() + "/transactions?" + query, ayse.token());

        assertValidationError(response, field);
    }

    @Test
    void fromAfterToIsRejected() {
        TestUser ayse = newUser("ayse");

        ApiResponse response = get("/api/wallets/" + ayse.walletNumber()
                + "/transactions?from=2026-12-16&to=2026-12-15", ayse.token());

        assertError(response, 400, "VALIDATION_ERROR");
        assertThat(response.body().required("errors").size()).as(response.raw()).isPositive();
    }

    // --- Helpers ---

    private ApiResponse history(TestUser user, String query) {
        ApiResponse response = get("/api/wallets/" + user.walletNumber() + "/transactions" + query, user.token());
        assertThat(response.status()).as(response.raw()).isEqualTo(200);
        return response;
    }

    private static JsonNode items(ApiResponse response) {
        return response.body().required("items");
    }

    private static List<Integer> amounts(ApiResponse response) {
        List<Integer> amounts = new ArrayList<>();
        for (JsonNode item : items(response)) {
            amounts.add(item.required("amount").decimalValue().intValueExact());
        }
        return amounts;
    }

    private static void assertPage(ApiResponse response, int page, int size, int totalItems, int totalPages) {
        assertThat(response.body().required("page").asInt()).as("page").isEqualTo(page);
        assertThat(response.body().required("size").asInt()).as("size").isEqualTo(size);
        assertThat(response.body().required("totalItems").asInt()).as("totalItems").isEqualTo(totalItems);
        assertThat(response.body().required("totalPages").asInt()).as("totalPages").isEqualTo(totalPages);
    }

    /** Deposits 1, 2, ... n lira, in this order. */
    private void depositOneToN(TestUser user, int n) {
        for (int i = 1; i <= n; i++) {
            assertThat(deposit(user, newKey(), String.valueOf(i)).status()).isEqualTo(201);
        }
    }

    private TestUser loginAgain(TestUser user) {
        ApiResponse login = post("/api/auth/login", null, null,
                "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(user.email(), PASSWORD));
        assertThat(login.status()).as(login.raw()).isEqualTo(200);
        return new TestUser(user.email(), login.text("accessToken"), user.walletNumber());
    }
}
