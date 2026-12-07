package com.neobank.neobank.shared;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mysql.MySQLContainer;

@TestConfiguration(proxyBeanMethods = false)
public class MySqlTestContainerConfiguration {

    @Bean
    @ServiceConnection
    public MySQLContainer mysql() {
        return new MySQLContainer("mysql:9.7.2");
    }

    @Bean
    @ServiceConnection(name = "redis")
    public GenericContainer<?> redis() {
        return new GenericContainer<>("redis:8.12.1").withExposedPorts(6379);
    }
}
