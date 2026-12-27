package com.anilcay.wallet.wallet;

import java.math.BigDecimal;

public record WalletResponse(String walletNumber, BigDecimal balance, String currency) {
}
