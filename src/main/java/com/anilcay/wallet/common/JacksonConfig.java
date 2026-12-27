package com.anilcay.wallet.common;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.MapperFeature;

@Configuration
public class JacksonConfig {

    /** Amounts must be JSON numbers. By default Jackson would also accept "10" or "" for a BigDecimal. */
    @Bean
    public JsonMapperBuilderCustomizer rejectStringsForNumbers() {
        return builder -> builder.disable(MapperFeature.ALLOW_COERCION_OF_SCALARS);
    }
}
