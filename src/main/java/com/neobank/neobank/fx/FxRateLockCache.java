package com.neobank.neobank.fx;

import com.neobank.neobank.fx.dto.FxRateLockResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.Optional;

@Component
@RequiredArgsConstructor
public class FxRateLockCache {

    private final StringRedisTemplate redisTemplate;

    private final ObjectMapper objectMapper;

    private final FxRateLockProperties properties;

    public void put(String customerEmail, FxRateLockResponse response) {
        redisTemplate.opsForValue().set(
                lockKey(customerEmail, response.lockId()),
                objectMapper.writeValueAsString(response),
                properties.duration()
        );
    }

    public Optional<FxRateLockResponse> get(String customerEmail, String lockId) {
        return Optional.ofNullable(redisTemplate.opsForValue().get(lockKey(customerEmail, lockId)))
                .map(json -> objectMapper.readValue(json, FxRateLockResponse.class));
    }

    private static String lockKey(String customerEmail, String lockId) {
        return "fx-rate-lock:" + customerEmail + ":" + lockId;
    }
}
