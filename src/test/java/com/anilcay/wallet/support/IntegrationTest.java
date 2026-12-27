package com.anilcay.wallet.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Starts the real application and calls it over HTTP, so every request runs in its own server
 * thread and its own transaction. Tests must not be {@code @Transactional}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(IntegrationTest.Config.class)
public abstract class IntegrationTest {

    protected static final String PASSWORD = "correct-horse-1";

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();

    @LocalServerPort
    private int port;

    @Autowired
    private DataSource dataSource;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected MutableClock clock;

    @TestConfiguration
    static class Config {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock();
        }

        @Bean
        FlywayMigrationStrategy guardedMigration() {
            return flyway -> {
                TestDatabaseGuard.check(flyway.getConfiguration().getDataSource());
                flyway.migrate();
            };
        }
    }

    @BeforeEach
    void cleanDatabase() {
        TestDatabaseGuard.check(dataSource);
        clock.reset();
        jdbc.execute("TRUNCATE users, wallets, transfers, ledger_entries, idempotency_keys RESTART IDENTITY");
    }

    /** The main invariant, checked after every test: a balance equals the sum of its entries. */
    @AfterEach
    void everyBalanceEqualsItsLedger() {
        List<Map<String, Object>> mismatches = jdbc.queryForList("""
                SELECT w.id, w.balance, COALESCE(SUM(l.amount), 0) AS ledger_total
                FROM wallets w LEFT JOIN ledger_entries l ON l.wallet_id = w.id
                GROUP BY w.id, w.balance
                HAVING w.balance <> COALESCE(SUM(l.amount), 0)
                """);
        assertThat(mismatches).as("wallets whose balance differs from their ledger").isEmpty();
    }

    // --- HTTP ---

    protected ApiResponse get(String path, String token) {
        return send("GET", path, token, null, null);
    }

    protected ApiResponse post(String path, String token, String idempotencyKey, String json) {
        return send("POST", path, token, idempotencyKey, json);
    }

    protected ApiResponse send(String method, String path, String token, String idempotencyKey, String json) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(30));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        if (json != null) {
            request.header("Content-Type", "application/json");
            request.method(method, HttpRequest.BodyPublishers.ofString(json));
        } else {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return execute(request.build());
    }

    /** For requests whose Content-Type or Accept header is not JSON. */
    protected ApiResponse postWithHeaders(String path, String token, String idempotencyKey,
            String contentType, String accept, String body) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", contentType)
                .header("Accept", accept)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return execute(request.build());
    }

    private ApiResponse execute(HttpRequest request) {
        try {
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            String raw = response.body();
            return new ApiResponse(response.statusCode(), raw, JSON.readTree(raw), response.headers());
        } catch (IOException e) {
            throw new IllegalStateException("Request failed: " + request.uri(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    // --- Shortcuts used by most tests ---

    protected static String newKey() {
        return UUID.randomUUID().toString();
    }

    protected TestUser newUser(String name) {
        String email = name + "@example.com";
        String credentials = "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD);
        assertThat(post("/api/auth/register", null, null, credentials).status()).isEqualTo(201);
        ApiResponse login = post("/api/auth/login", null, null, credentials);
        assertThat(login.status()).isEqualTo(200);
        return new TestUser(email, login.text("accessToken"), login.text("walletNumber"));
    }

    protected TestUser newUserWithBalance(String name, String amount) {
        TestUser user = newUser(name);
        assertThat(deposit(user, newKey(), amount).status()).isEqualTo(201);
        return user;
    }

    protected ApiResponse deposit(TestUser user, String key, String amount) {
        return post("/api/wallets/" + user.walletNumber() + "/deposits", user.token(), key,
                "{\"amount\":" + amount + "}");
    }

    protected ApiResponse transfer(TestUser sender, String receiverWalletNumber, String key, String amount) {
        return post("/api/transfers", sender.token(), key,
                "{\"receiverWalletNumber\":\"%s\",\"amount\":%s}".formatted(receiverWalletNumber, amount));
    }

    protected BigDecimal balanceOf(TestUser user) {
        ApiResponse response = get("/api/wallets/" + user.walletNumber(), user.token());
        assertThat(response.status()).isEqualTo(200);
        return response.decimal("balance");
    }

    protected int countRows(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    /** Runs every call in its own thread and releases all of them at the same moment. */
    protected static List<ApiResponse> runAtTheSameTime(List<Callable<ApiResponse>> calls) throws Exception {
        CountDownLatch ready = new CountDownLatch(calls.size());
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(calls.size())) {
            List<Future<ApiResponse>> futures = new ArrayList<>();
            for (Callable<ApiResponse> call : calls) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return call.call();
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<ApiResponse> responses = new ArrayList<>();
            for (Future<ApiResponse> future : futures) {
                responses.add(future.get(60, TimeUnit.SECONDS));
            }
            return responses;
        }
    }
}
