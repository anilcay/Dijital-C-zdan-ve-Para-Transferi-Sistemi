package com.anilcay.wallet.wallet;

import com.anilcay.wallet.common.ApiException;
import com.anilcay.wallet.common.ErrorCode;
import com.anilcay.wallet.idempotency.IdempotencyService;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WalletService {

    private static final String CURRENCY = "TRY";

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
        return walletRepository.findByUserId(userId).orElseThrow().getWalletNumber();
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
}
