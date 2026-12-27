package com.anilcay.wallet.transfer;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Validated at startup: the application does not start with a missing or negative limit. */
@Validated
@ConfigurationProperties("app")
public record TransferProperties(@NotNull @PositiveOrZero BigDecimal dailyTransferLimit) {
}
