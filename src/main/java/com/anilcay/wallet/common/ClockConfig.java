package com.anilcay.wallet.common;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {

    /** The only source of the current time, so that tests can replace it. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
