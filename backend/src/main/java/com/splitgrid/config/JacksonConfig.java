package com.splitgrid.config;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class JacksonConfig {

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer strictJacksonCustomizer() {
        return builder -> {
            SimpleModule strictNumbers = new SimpleModule("StrictIntegerModule");
            strictNumbers.addDeserializer(Long.class, new StrictLongDeserializer());
            strictNumbers.addDeserializer(long.class, new StrictLongDeserializer());
            strictNumbers.addDeserializer(Boolean.class, new StrictBooleanDeserializer());
            strictNumbers.addDeserializer(boolean.class, new StrictBooleanDeserializer());

            builder
                .modulesToInstall(strictNumbers, new JavaTimeModule())
                .featuresToEnable(
                    JsonParser.Feature.STRICT_DUPLICATE_DETECTION,
                    DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                    DeserializationFeature.FAIL_ON_TRAILING_TOKENS
                )
                .featuresToDisable(
                    DeserializationFeature.ACCEPT_FLOAT_AS_INT,
                    SerializationFeature.WRITE_DATES_AS_TIMESTAMPS
                )
                .serializationInclusion(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL);
        };
    }

    /**
     * Rejects floats, scientific notation (parsed as VALUE_NUMBER_FLOAT), strings, and booleans.
     * Ensures paise amounts are exact JSON integers matching API_SPECIFICATION.md.
     */
    static final class StrictLongDeserializer extends JsonDeserializer<Long> {
        @Override
        public Long deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            JsonToken token = p.currentToken();
            if (token != JsonToken.VALUE_NUMBER_INT) {
                throw InvalidFormatException.from(
                    p,
                    "Expected exact JSON integer without decimals or exponent",
                    p.getText(),
                    Long.class
                );
            }
            return p.getLongValue();
        }
    }

    static final class StrictBooleanDeserializer extends JsonDeserializer<Boolean> {
        @Override
        public Boolean deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            JsonToken token = p.currentToken();
            if (token != JsonToken.VALUE_TRUE && token != JsonToken.VALUE_FALSE) {
                throw InvalidFormatException.from(
                    p,
                    "Expected JSON boolean true or false",
                    p.getText(),
                    Boolean.class
                );
            }
            return p.getBooleanValue();
        }
    }
}
