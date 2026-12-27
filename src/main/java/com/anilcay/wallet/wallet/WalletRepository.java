package com.anilcay.wallet.wallet;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WalletRepository extends JpaRepository<Wallet, Long> {

    boolean existsByWalletNumber(String walletNumber);

    Optional<Wallet> findByUserId(Long userId);

    Optional<Wallet> findByWalletNumberAndUserId(String walletNumber, Long userId);

    /**
     * Reads only the id. An entity loaded before the lock would stay in Hibernate's session, and
     * the locking query would then return that same object with its old balance.
     */
    @Query("SELECT w.id FROM Wallet w WHERE w.walletNumber = :walletNumber AND w.userId = :userId")
    Optional<Long> findIdByWalletNumberAndUserId(
            @Param("walletNumber") String walletNumber, @Param("userId") Long userId);

    /** Native, because Hibernate's PESSIMISTIC_WRITE becomes FOR NO KEY UPDATE on PostgreSQL. */
    @Query(value = "SELECT * FROM wallets WHERE id = :id FOR UPDATE", nativeQuery = true)
    Wallet lockById(@Param("id") Long id);
}
