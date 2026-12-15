package com.neobank.neobank.shared;

import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.support.AbstractTestExecutionListener;

// Every context shares one Redis, so lockouts, rate limits and sessions would leak from test to test.
// Registered for all tests in META-INF/spring.factories; contexts without Redis are skipped.
public class RedisResetTestExecutionListener extends AbstractTestExecutionListener {

    @Override
    public void beforeTestMethod(TestContext testContext) {
        testContext.getApplicationContext()
                .getBeanProvider(RedisConnectionFactory.class)
                .ifAvailable(connectionFactory -> {
                    try (RedisConnection connection = connectionFactory.getConnection()) {
                        connection.serverCommands().flushDb();
                    }
                });
    }
}
