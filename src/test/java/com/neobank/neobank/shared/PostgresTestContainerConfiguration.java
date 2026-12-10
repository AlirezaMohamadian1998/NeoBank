package com.neobank.neobank.shared;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.postgresql.PostgreSQLContainer;

@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestContainerConfiguration {

    private static final int MAILPIT_SMTP_PORT = 1025;
    private static final int MAILPIT_API_PORT = 8025;

    @Bean
    @ServiceConnection
    public PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:17-alpine");
    }

    @Bean
    @ServiceConnection(name = "redis")
    public GenericContainer<?> redis() {
        return new GenericContainer<>("redis:8.12.1").withExposedPorts(6379);
    }

    @Bean
    public GenericContainer<?> mailpit() {
        return new GenericContainer<>("axllent/mailpit:v1.34.1")
                .withEnv("MP_ENABLE_CHAOS", "true")
                .withExposedPorts(MAILPIT_SMTP_PORT, MAILPIT_API_PORT)
                .waitingFor(Wait.forHttp("/api/v1/info").forPort(MAILPIT_API_PORT));
    }

    // Boot has no service connection for Mailpit
    @Bean
    public DynamicPropertyRegistrar mailpitProperties(GenericContainer<?> mailpit) {
        return registry -> {
            registry.add("spring.mail.host", mailpit::getHost);
            registry.add("spring.mail.port", () -> mailpit.getMappedPort(MAILPIT_SMTP_PORT));
        };
    }

    @Bean
    public MailpitClient mailpitClient(GenericContainer<?> mailpit) {
        return new MailpitClient("http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(MAILPIT_API_PORT));
    }
}
