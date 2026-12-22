package com.neobank.neobank.operations;

import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.TestContainerConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.actuate.endpoint.CompositeHealthDescriptor;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import({TestContainerConfiguration.class, KafkaTestContainerConfiguration.class})
class HealthProbesIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private HealthEndpoint healthEndpoint;

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"})
    void healthIsPublicAndShowsOnlyTheStatus(String path) throws Exception {
        mockMvc.perform(get(path))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void customersSeeOnlyTheStatus() throws Exception {
        mockMvc.perform(get("/actuator/health").with(user("customer@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/actuator/health/readiness"})
    void adminsSeeTheStatusOfEachDependency(String path) throws Exception {
        mockMvc.perform(get(path).with(user("admin:admin@neobank.test").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.db.status").value("UP"))
                .andExpect(jsonPath("$.components.redis.status").value("UP"));
    }

    @Test
    void adminsSeeKafkasStatus() throws Exception {
        mockMvc.perform(get("/actuator/health").with(user("admin:admin@neobank.test").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.kafka.status").value("UP"))
                .andExpect(jsonPath("$.components.kafka.details.brokers").value(1));
    }

    @Test
    void readinessChecksWhatRequestsNeedAndLivenessChecksNoDependency() {
        assertThat(componentsOf("readiness")).containsExactlyInAnyOrder("readinessState", "db", "redis");
        // A database or Redis outage must not look like a broken app that needs a restart
        assertThat(componentsOf("liveness")).containsExactly("livenessState");
    }

    @Test
    void otherActuatorEndpointsAreNotExposed() throws Exception {
        mockMvc.perform(get("/actuator/env").with(user("customer@example.com")))
                .andExpect(status().isNotFound());
    }

    private Iterable<String> componentsOf(String group) {
        return ((CompositeHealthDescriptor) healthEndpoint.healthForPath(group)).getComponents().keySet();
    }
}
