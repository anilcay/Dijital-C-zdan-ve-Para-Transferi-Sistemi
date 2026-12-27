package com.anilcay.wallet.wallet;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

// @DecimalMax is not redundant: for an extreme exponent such as 1e2147483647 the digit count
// inside @Digits overflows int and the value would pass.
public record DepositRequest(
        @NotNull @Positive @Digits(integer = 12, fraction = 2) @DecimalMax("999999999999.99") BigDecimal amount) {
}
