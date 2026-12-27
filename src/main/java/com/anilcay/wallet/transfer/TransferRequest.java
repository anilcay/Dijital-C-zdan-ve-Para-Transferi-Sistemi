package com.anilcay.wallet.transfer;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

// The amount rules are the same as in DepositRequest, which explains why @DecimalMax is needed.
public record TransferRequest(
        @NotNull
        @Pattern(regexp = "[1-9][0-9]{11}", message = "must be 12 digits and not start with 0")
        String receiverWalletNumber,

        @NotNull @Positive @Digits(integer = 12, fraction = 2) @DecimalMax("999999999999.99")
        BigDecimal amount) {
}
