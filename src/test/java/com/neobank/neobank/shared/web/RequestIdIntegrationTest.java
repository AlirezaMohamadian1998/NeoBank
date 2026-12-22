package com.neobank.neobank.shared.web;

import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.TestContainerConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import({TestContainerConfiguration.class, KafkaTestContainerConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
class RequestIdIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void aRequestThatSecurityRefusesStillCarriesItsIdInTheResponseAndTheLog(CapturedOutput output) throws Exception {
        mockMvc.perform(get("/api/accounts").header("X-Request-Id", "refused-request-1"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Request-Id", "refused-request-1"));

        assertThat(output.toString().lines())
                .anyMatch(line -> line.contains("[refused-request-1]") && line.contains("GET /api/accounts 401 "));
    }
}
