package com.anilcay.wallet.wallet;

import java.util.List;

public record TransactionPageResponse(
        List<TransactionResponse> items, int page, int size, long totalItems, long totalPages) {
}
