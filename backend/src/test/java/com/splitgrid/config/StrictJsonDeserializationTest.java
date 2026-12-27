package com.splitgrid.config;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitgrid.contract.ContractDtos;
import com.splitgrid.proof.ProofDtos;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

class StrictJsonDeserializationTest {

    private ObjectMapper mapper;

    @BeforeEach
    void setup() {
        Jackson2ObjectMapperBuilder builder = new Jackson2ObjectMapperBuilder();
        new JacksonConfig().strictJacksonCustomizer().customize(builder);
        mapper = builder.build();
    }

    @Test
    void rejectsFloatExponentAndStringAmounts() {
        String base = "{\"workerId\":\"00000000-0000-4000-8000-000000000002\",\"title\":\"T\",\"totalMinor\":%s,\"milestones\":[]}";
        for (String bad : new String[]{"100.5", "100.0", "1e5", "\"100\""}) {
            assertThatThrownBy(() -> mapper.readValue(String.format(base, bad), ContractDtos.CreateContractRequest.class))
                .as("Should reject %s", bad)
                .isInstanceOf(Exception.class);
        }
    }

    @Test
    void rejectsUnknownFieldsAndDuplicateKeys() {
        String unknown = "{\"token\":\"abc\",\"confirmed\":true,\"amountMinor\":1}";
        assertThatThrownBy(() -> mapper.readValue(unknown, ProofDtos.VerifyMilestoneRequest.class))
            .isInstanceOf(Exception.class);

        String duplicate = "{\"token\":\"a\",\"token\":\"b\",\"confirmed\":true}";
        assertThatThrownBy(() -> mapper.readValue(duplicate, ProofDtos.VerifyMilestoneRequest.class))
            .isInstanceOf(Exception.class);
    }

    @Test
    void rejectsStringBoolean() {
        String badBool = "{\"token\":\"abc\",\"confirmed\":\"true\"}";
        assertThatThrownBy(() -> mapper.readValue(badBool, ProofDtos.VerifyMilestoneRequest.class))
            .isInstanceOf(Exception.class);
    }
}
