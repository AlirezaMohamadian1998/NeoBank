package com.neobank.neobank.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.HexFormat;
import java.util.List;

@Service
@RequiredArgsConstructor
public class IpRateLimitService {

    // Counts the request in one atomic step. The first request starts the window and later ones never extend it.
    // Returns 0 within the limit, otherwise the seconds left in the window (at least 1, as TTL rounds)
    private static final RedisScript<Long> COUNT_REQUEST = RedisScript.of("""
            local requests = redis.call('INCR', KEYS[1])
            local ttl = redis.call('TTL', KEYS[1])
            if ttl < 0 then
                redis.call('EXPIRE', KEYS[1], ARGV[2])
                ttl = tonumber(ARGV[2])
            end
            if requests <= tonumber(ARGV[1]) then
                return 0
            end
            return math.max(1, ttl)
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    public long secondsUntilAllowed(String counter, IpRateLimitProperties.Limit limit, String clientIp) {
        return redisTemplate.execute(
                COUNT_REQUEST,
                List.of("ip-rate:" + counter + ":" + clientKey(clientIp)),
                String.valueOf(limit.maxRequests()),
                String.valueOf(limit.window().toSeconds())
        );
    }

    // An IPv6 client usually gets a whole /64 and can switch addresses inside it, so it counts per /64.
    // Only literals with ':' are parsed, so this never triggers a DNS lookup
    static String clientKey(String clientIp) {
        if (!clientIp.contains(":")) {
            return clientIp;
        }
        int zoneStart = clientIp.indexOf('%');
        String literal = zoneStart < 0 ? clientIp : clientIp.substring(0, zoneStart);
        InetAddress address;
        try {
            address = InetAddress.getByName(literal);
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("Not an IP address: " + clientIp, e);
        }
        if (address instanceof Inet4Address) {
            return address.getHostAddress();
        }
        return HexFormat.of().formatHex(address.getAddress(), 0, 8) + "/64";
    }
}
