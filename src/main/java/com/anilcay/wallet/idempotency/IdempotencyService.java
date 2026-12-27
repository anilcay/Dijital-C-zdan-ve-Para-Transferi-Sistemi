package com.anilcay.wallet.idempotency;

import com.anilcay.wallet.common.ApiException;
import com.anilcay.wallet.common.ErrorCode;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Makes sure that repeating a money request does not move the money again.
 *
 * <p>The key is stored in the caller's transaction (MANDATORY: calling without one is an error).
 * If the request fails, the key is rolled back with it and can be used again.
 */
@Service
public class IdempotencyService {

    private static final Pattern VALID_KEY = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final IdempotencyRepository idempotencyRepository;
    private final Clock clock;

    public IdempotencyService(IdempotencyRepository idempotencyRepository, Clock clock) {
        this.idempotencyRepository = idempotencyRepository;
        this.clock = clock;
    }

    public void validateKey(String key) {
        if (!VALID_KEY.matcher(key).matches()) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_INVALID);
        }
    }

    /**
     * Reserves the key for this request.
     *
     * @return empty if the request is new, otherwise the ledger entry id of the first, completed request
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Long> reserveKey(Long userId, String key, String requestSummary) {
        int inserted = idempotencyRepository.insertIfAbsent(
                userId, key, requestSummary, clock.instant().truncatedTo(ChronoUnit.MICROS));
        if (inserted == 1) {
            return Optional.empty();
        }
        // The first request has committed. READ COMMITTED lets this new statement see its row.
        IdempotencyRecord first = idempotencyRepository.findByUserIdAndIdempotencyKey(userId, key).orElseThrow();
        if (!first.getRequestSummary().equals(requestSummary)) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_CONFLICT);
        }
        return Optional.of(first.getLedgerEntryId());
    }

    /** Must be the last step of the caller, so that a committed key always points to its result. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void attachResult(Long userId, String key, Long ledgerEntryId) {
        idempotencyRepository.attachLedgerEntry(userId, key, ledgerEntryId);
    }
}
