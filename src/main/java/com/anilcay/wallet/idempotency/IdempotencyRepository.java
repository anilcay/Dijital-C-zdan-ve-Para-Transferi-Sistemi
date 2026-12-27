package com.anilcay.wallet.idempotency;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IdempotencyRepository extends JpaRepository<IdempotencyRecord, Long> {

    /**
     * Returns 1 if the key was new, 0 if it already existed. If another transaction has inserted
     * the same key but not finished yet, PostgreSQL makes this statement wait for it.
     */
    @Modifying
    @Query(value = """
            INSERT INTO idempotency_keys (user_id, idempotency_key, request_summary, created_at)
            VALUES (:userId, :key, :summary, :createdAt)
            ON CONFLICT (user_id, idempotency_key) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("userId") Long userId, @Param("key") String key,
            @Param("summary") String summary, @Param("createdAt") Instant createdAt);

    Optional<IdempotencyRecord> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

    @Modifying
    @Query("""
            UPDATE IdempotencyRecord r SET r.ledgerEntryId = :ledgerEntryId
            WHERE r.userId = :userId AND r.idempotencyKey = :key
            """)
    int attachLedgerEntry(@Param("userId") Long userId, @Param("key") String key,
            @Param("ledgerEntryId") Long ledgerEntryId);
}
