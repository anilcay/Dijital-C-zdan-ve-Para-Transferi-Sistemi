package com.anilcay.wallet.wallet;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** In every query the start time is included and the end time is not. */
public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    /** Zero or negative, because TRANSFER_OUT amounts are negative. */
    @Query("""
            SELECT COALESCE(SUM(l.amount), 0) FROM LedgerEntry l
            WHERE l.walletId = :walletId
              AND l.type = com.anilcay.wallet.wallet.LedgerEntryType.TRANSFER_OUT
              AND l.createdAt >= :startTime AND l.createdAt < :endTime
            """)
    BigDecimal sumOutgoingTransfers(@Param("walletId") Long walletId,
            @Param("startTime") Instant startTime, @Param("endTime") Instant endTime);

    /**
     * One query for the whole page. The other side of a transfer is the other entry with the same
     * transfer id. Deposits have none, so LEFT JOIN keeps them with a null wallet number.
     */
    @Query("""
            SELECT new com.anilcay.wallet.wallet.TransactionResponse(
                l.id, l.type, l.amount, l.balanceAfter, w.walletNumber, l.transferId, l.createdAt)
            FROM LedgerEntry l
            LEFT JOIN LedgerEntry otherSide ON otherSide.transferId = l.transferId AND otherSide.id <> l.id
            LEFT JOIN Wallet w ON w.id = otherSide.walletId
            WHERE l.walletId = :walletId AND l.createdAt >= :startTime AND l.createdAt < :endTime
            ORDER BY l.createdAt DESC, l.id DESC
            """)
    List<TransactionResponse> findTransactions(@Param("walletId") Long walletId,
            @Param("startTime") Instant startTime, @Param("endTime") Instant endTime, Pageable pageable);

    @Query("""
            SELECT COUNT(l) FROM LedgerEntry l
            WHERE l.walletId = :walletId AND l.createdAt >= :startTime AND l.createdAt < :endTime
            """)
    long countTransactions(@Param("walletId") Long walletId,
            @Param("startTime") Instant startTime, @Param("endTime") Instant endTime);
}
