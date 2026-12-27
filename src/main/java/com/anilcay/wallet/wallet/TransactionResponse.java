package com.anilcay.wallet.wallet;

import java.math.BigDecimal;
import java.time.Instant;

/** The API view of one ledger entry. Counterparty and transfer id are null for deposits. */
public record TransactionResponse(
        Long id,
        LedgerEntryType type,
        BigDecimal amount,
        BigDecimal balanceAfter,
        String counterpartyWalletNumber,
        Long transferId,
        Instant createdAt) {

    public static TransactionResponse of(LedgerEntry entry, String counterpartyWalletNumber) {
        return new TransactionResponse(entry.getId(), entry.getType(), entry.getAmount(), entry.getBalanceAfter(),
                counterpartyWalletNumber, entry.getTransferId(), entry.getCreatedAt());
    }
}
