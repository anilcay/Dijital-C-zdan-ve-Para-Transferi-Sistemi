package com.anilcay.wallet.common;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/** Times are stored in UTC, but a "day" always means a calendar day in Istanbul. */
public final class IstanbulTime {

    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

    private IstanbulTime() {
    }

    public static LocalDate dayOf(Instant instant) {
        return LocalDate.ofInstant(instant, ISTANBUL);
    }

    public static Instant startOf(LocalDate day) {
        return day.atStartOfDay(ISTANBUL).toInstant();
    }
}
