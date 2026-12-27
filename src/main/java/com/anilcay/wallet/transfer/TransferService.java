package com.anilcay.wallet.transfer;

import com.anilcay.wallet.common.ApiException;
import com.anilcay.wallet.common.ErrorCode;
import com.anilcay.wallet.common.IstanbulTime;
import com.anilcay.wallet.idempotency.IdempotencyService;
import com.anilcay.wallet.wallet.LedgerEntry;
import com.anilcay.wallet.wallet.LedgerEntryRepository;
import com.anilcay.wallet.wallet.LedgerEntryType;
import com.anilcay.wallet.wallet.TransactionResponse;
import com.anilcay.wallet.wallet.Wallet;
import com.anilcay.wallet.wallet.WalletRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransferService {

    private final WalletRepository walletRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final TransferRepository transferRepository;
    private final IdempotencyService idempotencyService;
    private final BigDecimal dailyLimit;
    private final Clock clock;

    public TransferService(WalletRepository walletRepository, LedgerEntryRepository ledgerEntryRepository,
            TransferRepository transferRepository, IdempotencyService idempotencyService,
            TransferProperties properties, Clock clock) {
        this.walletRepository = walletRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.transferRepository = transferRepository;
        this.idempotencyService = idempotencyService;
        this.dailyLimit = properties.dailyTransferLimit();
        this.clock = clock;
    }

    /** One transaction: either every row below is written or none of them. */
    @Transactional
    public TransactionResponse transfer(
            Long userId, String receiverWalletNumber, BigDecimal requestedAmount, String idempotencyKey) {
        idempotencyService.validateKey(idempotencyKey);
        // 100 and 100.00 are the same request. Never rounds: validation allows at most two decimals.
        BigDecimal amount = requestedAmount.setScale(2);

        String senderWalletNumber = walletRepository.findWalletNumberByUserId(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.WALLET_NOT_FOUND));
        if (senderWalletNumber.equals(receiverWalletNumber)) {
            throw new ApiException(ErrorCode.SELF_TRANSFER);
        }

        String summary = "TRANSFER|" + receiverWalletNumber + "|" + amount.toPlainString();
        Optional<Long> firstResult = idempotencyService.reserveKey(userId, idempotencyKey, summary);
        if (firstResult.isPresent()) {
            LedgerEntry firstEntry = ledgerEntryRepository.findById(firstResult.get()).orElseThrow();
            // The summaries were equal, so the first request had this same receiver.
            return TransactionResponse.of(firstEntry, receiverWalletNumber);
        }

        // Only ids are read before the lock, see WalletRepository.findIdByWalletNumberAndUserId.
        Long senderId = walletRepository.findIdByWalletNumber(senderWalletNumber).orElseThrow();
        Long receiverId = walletRepository.findIdByWalletNumber(receiverWalletNumber)
                .orElseThrow(() -> new ApiException(ErrorCode.RECEIVER_NOT_FOUND));

        // Always the smaller id first. If A->B and B->A locked in different orders, each could hold
        // one wallet and wait for the other one forever (deadlock).
        Wallet first = walletRepository.lockById(Math.min(senderId, receiverId));
        Wallet second = walletRepository.lockById(Math.max(senderId, receiverId));
        Wallet sender = first.getId().equals(senderId) ? first : second;
        Wallet receiver = first.getId().equals(senderId) ? second : first;

        // Read after the locks: a request that waited over midnight belongs to the new day.
        // Truncated to what PostgreSQL stores, so a repeated request returns exactly the same time.
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);

        if (sender.getBalance().compareTo(amount) < 0) {
            throw new ApiException(ErrorCode.INSUFFICIENT_BALANCE);
        }
        // Safe under concurrency: every transfer of this sender needs the lock we hold.
        if (sentOnDayOf(now, senderId).add(amount).compareTo(dailyLimit) > 0) {
            throw new ApiException(ErrorCode.DAILY_LIMIT_EXCEEDED);
        }

        sender.debit(amount); // Hibernate writes the new balances at commit.
        receiver.credit(amount);
        Transfer transfer = transferRepository.save(new Transfer(senderId, receiverId, amount, now));
        LedgerEntry outgoing = ledgerEntryRepository.save(new LedgerEntry(senderId, transfer.getId(),
                LedgerEntryType.TRANSFER_OUT, amount.negate(), sender.getBalance(), now));
        ledgerEntryRepository.save(new LedgerEntry(receiverId, transfer.getId(),
                LedgerEntryType.TRANSFER_IN, amount, receiver.getBalance(), now));
        idempotencyService.attachResult(userId, idempotencyKey, outgoing.getId());
        return TransactionResponse.of(outgoing, receiverWalletNumber);
    }

    private BigDecimal sentOnDayOf(Instant now, Long walletId) {
        LocalDate today = IstanbulTime.dayOf(now);
        BigDecimal outgoingSum = ledgerEntryRepository.sumOutgoingTransfers(
                walletId, IstanbulTime.startOf(today), IstanbulTime.startOf(today.plusDays(1)));
        return outgoingSum.negate(); // TRANSFER_OUT amounts are stored as negative numbers.
    }
}
