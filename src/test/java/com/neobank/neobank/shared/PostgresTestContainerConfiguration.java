package com.neobank.neobank.shared;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

// Started once per JVM and shared by every cached context. Not beans: Boot stops container beans when
// their context closes, which would cut off the contexts still shutting down. Testcontainers removes
// them when the JVM exits.
@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestContainerConfiguration {

    private static final int REDIS_PORT = 6379;
    private static final int MAILPIT_SMTP_PORT = 1025;
    private static final int MAILPIT_API_PORT = 8025;

    // Every cached context (up to 32) keeps its own pool of 10 connections open, more than the default 100
    public static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17")
            .withCommand("postgres", "-c", "max_connections=400");

    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8.12.1").withExposedPorts(REDIS_PORT);

    private static final GenericContainer<?> MAILPIT = new GenericContainer<>("axllent/mailpit:v1.34.1")
            .withEnv("MP_ENABLE_CHAOS", "true")
            .withExposedPorts(MAILPIT_SMTP_PORT, MAILPIT_API_PORT)
            .waitingFor(Wait.forHttp("/api/v1/info").forPort(MAILPIT_API_PORT));

    static {
        Startables.deepStart(POSTGRES, REDIS, MAILPIT).join();
    }

    // Runs once per context: each context gets its own empty database, as it had its own container before
    @Bean
    public DynamicPropertyRegistrar containerProperties() {
        String databaseUrl = createDatabase();
        return registry -> {
            registry.add("spring.datasource.url", () -> databaseUrl);
            registry.add("spring.datasource.username", POSTGRES::getUsername);
            registry.add("spring.datasource.password", POSTGRES::getPassword);
            registry.add("spring.data.redis.host", REDIS::getHost);
            registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(REDIS_PORT));
            registry.add("spring.data.redis.password", () -> "");
            registry.add("spring.mail.host", MAILPIT::getHost);
            registry.add("spring.mail.port", () -> MAILPIT.getMappedPort(MAILPIT_SMTP_PORT));
        };
    }

    @Bean
    public MailpitClient mailpitClient() {
        return new MailpitClient("http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(MAILPIT_API_PORT));
    }

    private static String createDatabase() {
        String name = "test_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE " + name);
        } catch (SQLException e) {
            throw new IllegalStateException("Could not create test database " + name, e);
        }
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT) + "/" + name;
    }
}
