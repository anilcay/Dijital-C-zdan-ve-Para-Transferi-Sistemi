package com.anilcay.wallet.wallet;

import com.anilcay.wallet.common.ApiException;
import com.anilcay.wallet.common.ErrorCode;
import com.anilcay.wallet.common.IstanbulTime;
import com.anilcay.wallet.idempotency.IdempotencyService;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WalletService {

    private static final String CURRENCY = "TRY";

    // Used when the client gives no date, so that the query always has both limits.
    private static final LocalDate FIRST_DAY = LocalDate.of(1970, 1, 1);
    private static final LocalDate LAST_DAY = LocalDate.of(9999, 12, 31);

    private final WalletRepository walletRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final IdempotencyService idempotencyService;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public WalletService(WalletRepository walletRepository, LedgerEntryRepository ledgerEntryRepository,
            IdempotencyService idempotencyService, Clock clock) {
        this.walletRepository = walletRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.idempotencyService = idempotencyService;
        this.clock = clock;
    }

    @Transactional
    public Wallet createWallet(Long userId, Instant createdAt) {
        return walletRepository.save(new Wallet(userId, newWalletNumber(), createdAt));
    }

    /** 12 random digits, the first one not 0. */
    private String newWalletNumber() {
        String number;
        do {
            number = Long.toString(random.nextLong(100_000_000_000L, 1_000_000_000_000L));
        } while (walletRepository.existsByWalletNumber(number));
        return number;
    }

    public String getWalletNumber(Long userId) {
        return walletRepository.findWalletNumberByUserId(userId).orElseThrow();
    }

    public WalletResponse getWallet(Long userId, String walletNumber) {
        // Searching by number and owner together makes "not yours" and "does not exist" the same answer.
        Wallet wallet = walletRepository.findByWalletNumberAndUserId(walletNumber, userId)
                .orElseThrow(() -> new ApiException(ErrorCode.WALLET_NOT_FOUND));
        return new WalletResponse(wallet.getWalletNumber(), wallet.getBalance(), CURRENCY);
    }

    @Transactional
    public TransactionResponse deposit(
            Long userId, String walletNumber, BigDecimal requestedAmount, String idempotencyKey) {
        idempotencyService.validateKey(idempotencyKey);
        // 100 and 100.00 are the same request. Never rounds: validation allows at most two decimals.
        BigDecimal amount = requestedAmount.setScale(2);

        Long walletId = walletRepository.findIdByWalletNumberAndUserId(walletNumber, userId)
                .orElseThrow(() -> new ApiException(ErrorCode.WALLET_NOT_FOUND));

        String summary = "DEPOSIT|" + walletNumber + "|" + amount.toPlainString();
        Optional<Long> firstResult = idempotencyService.reserveKey(userId, idempotencyKey, summary);
        if (firstResult.isPresent()) {
            LedgerEntry firstEntry = ledgerEntryRepository.findById(firstResult.get()).orElseThrow();
            return TransactionResponse.of(firstEntry, null);
        }

        Wallet wallet = walletRepository.lockById(walletId);
        // Read after the lock, so entries of one wallet get their times in the order they happened.
        // Truncated to what PostgreSQL stores, so a repeated request returns exactly the same time.
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);

        wallet.credit(amount); // Hibernate writes the new balance at commit.
        LedgerEntry entry = ledgerEntryRepository.save(new LedgerEntry(
                walletId, null, LedgerEntryType.DEPOSIT, amount, wallet.getBalance(), now));
        idempotencyService.attachResult(userId, idempotencyKey, entry.getId());
        return TransactionResponse.of(entry, null);
    }

    // REPEATABLE_READ: the count and the page see the same data even if a transaction commits in between.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TransactionPageResponse getTransactions(
            Long userId, String walletNumber, LocalDate from, LocalDate to, int page, int size) {
        checkYear("from", from);
        checkYear("to", to);
        if (from != null && to != null && from.isAfter(to)) {
            throw ApiException.invalidField("from", "must not be after 'to'");
        }
        Long walletId = walletRepository.findIdByWalletNumberAndUserId(walletNumber, userId)
                .orElseThrow(() -> new ApiException(ErrorCode.WALLET_NOT_FOUND));

        Instant startTime = IstanbulTime.startOf(from != null ? from : FIRST_DAY);
        // 'to' is included, so the range ends where the next day starts.
        Instant endTime = IstanbulTime.startOf((to != null ? to : LAST_DAY).plusDays(1));

        long totalItems = ledgerEntryRepository.countTransactions(walletId, startTime, endTime);
        long totalPages = (totalItems + size - 1) / size; // rounds up
        // Spring Data fails for a very large offset, so a page after the last one is not queried at all.
        List<TransactionResponse> items = page < totalPages
                ? ledgerEntryRepository.findTransactions(walletId, startTime, endTime, PageRequest.of(page, size))
                : List.of();
        return new TransactionPageResponse(items, page, size, totalItems, totalPages);
    }

    /** Java also parses years such as +999999999, which PostgreSQL cannot store. */
    private static void checkYear(String field, LocalDate date) {
        if (date != null && (date.getYear() < 1 || date.getYear() > 9999)) {
            throw ApiException.invalidField(field, "must have a year between 0001 and 9999");
        }
    }
}
