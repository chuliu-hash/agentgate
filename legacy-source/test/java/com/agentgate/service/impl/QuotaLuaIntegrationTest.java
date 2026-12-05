package com.agentgate.service.impl;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 可选真实 Redis 回归测试：-Dagentgate.test.redis=true，可配置 host/port/password 同名前缀属性。
 * 仅创建并清理本次随机前缀 key，不使用 FLUSHDB，不修改业务数据。
 */
@EnabledIfSystemProperty(named = "agentgate.test.redis", matches = "true")
class QuotaLuaIntegrationTest {

    private static LettuceConnectionFactory factory;
    private static StringRedisTemplate redis;
    private static DefaultRedisScript<Long> reserveScript;
    private static DefaultRedisScript<Long> completeScript;
    private final List<String> cleanupKeys = new ArrayList<>();

    @BeforeAll
    static void connect() {
        RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(
                System.getProperty("agentgate.test.redis.host", "127.0.0.1"),
                Integer.getInteger("agentgate.test.redis.port", 6379));
        String password = System.getProperty("agentgate.test.redis.password", "");
        if (!password.isEmpty()) {
            config.setPassword(password);
        }
        factory = new LettuceConnectionFactory(config);
        factory.afterPropertiesSet();
        redis = new StringRedisTemplate(factory);
        reserveScript = script("lua/rate_limit_consume.lua");
        completeScript = script("lua/quota_complete.lua");
    }

    @AfterEach
    void cleanup() {
        redis.delete(cleanupKeys);
    }

    @AfterAll
    static void disconnect() {
        factory.destroy();
    }

    @Test
    void successKeepsQuotaAndCannotBeRefundedLater() {
        List<String> keys = keys();
        assertEquals(1L, reserve(keys, 10, 100));
        assertEquals(1L, complete(keys, true));
        assertEquals(0L, complete(keys, false));
        assertEquals("1", redis.opsForValue().get(keys.get(1)));
        assertEquals("1", redis.opsForValue().get(keys.get(2)));
        assertFalse(redis.hasKey(keys.get(3)));
    }

    @Test
    void failureRefundsOnceAndDoesNotRefundQpsOrRemoveTtl() {
        List<String> keys = keys();
        assertEquals(1L, reserve(keys, 10, 100));
        assertEquals(1L, complete(keys, false));
        assertEquals(0L, complete(keys, false));
        assertEquals("0", redis.opsForValue().get(keys.get(1)));
        assertEquals("0", redis.opsForValue().get(keys.get(2)));
        assertEquals("9", redis.opsForHash().get(keys.get(0), "tokens"));
        assertTrue(redis.getExpire(keys.get(1)) > 0);
        assertTrue(redis.getExpire(keys.get(2)) > 0);
    }

    @Test
    void concurrentRequestsCannotAllPassLastAvailableQuota() throws Exception {
        List<String> first = keys();
        List<List<String>> requests = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            String marker = first.get(3) + ":" + i;
            cleanupKeys.add(marker);
            requests.add(Arrays.asList(first.get(0), first.get(1), first.get(2), marker));
        }
        ExecutorService pool = Executors.newFixedThreadPool(12);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Long>> results = new ArrayList<>();
            for (List<String> request : requests) {
                results.add(pool.submit(() -> {
                    start.await();
                    return reserve(request, 100, 1);
                }));
            }
            start.countDown();
            int accepted = 0;
            for (Future<Long> result : results) {
                long value = result.get(10, TimeUnit.SECONDS);
                if (value == 1L) {
                    accepted++;
                } else {
                    assertEquals(-1L, value);
                }
            }
            assertEquals(1, accepted);
            assertEquals("1", redis.opsForValue().get(first.get(1)));
            assertEquals("1", redis.opsForValue().get(first.get(2)));
            assertEquals("99", redis.opsForHash().get(first.get(0), "tokens"));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void refundDoesNotRecreateExpiredPeriodOrTouchNextPeriod() {
        List<String> old = keys();
        List<String> next = keys();
        assertEquals(1L, reserve(old, 10, 100));
        assertEquals(1L, reserve(next, 10, 100));
        redis.delete(old.get(1));

        assertEquals(1L, complete(old, false));

        assertNull(redis.opsForValue().get(old.get(1)));
        assertEquals("0", redis.opsForValue().get(old.get(2)));
        assertEquals("1", redis.opsForValue().get(next.get(1)));
        assertEquals("1", redis.opsForValue().get(next.get(2)));
    }

    @Test
    void quotaRejectionDoesNotConsumeTokenOrCreateReservation() {
        List<String> keys = keys();
        redis.opsForValue().set(keys.get(2), "100");

        assertEquals(-2L, reserve(keys, 10, 100));

        assertFalse(redis.hasKey(keys.get(0)));
        assertFalse(redis.hasKey(keys.get(1)));
        assertFalse(redis.hasKey(keys.get(3)));
        assertEquals("100", redis.opsForValue().get(keys.get(2)));
    }

    @Test
    void refundMakesQuotaAvailableToNextRequest() {
        List<String> keys = keys();
        assertEquals(1L, reserve(keys, 10, 1));
        assertEquals(1L, complete(keys, false));
        // 使用新的请求凭据，保留相同的 app/api 与日/月计数。
        String newMarker = keys.get(3) + ":retry";
        cleanupKeys.add(newMarker);
        assertEquals(1L, reserve(Arrays.asList(keys.get(0), keys.get(1), keys.get(2), newMarker), 10, 1));
        assertEquals("1", redis.opsForValue().get(keys.get(1)));
    }

    private List<String> keys() {
        String prefix = "agentgate:test:quota:" + UUID.randomUUID();
        List<String> keys = Arrays.asList(prefix + ":rate", prefix + ":day", prefix + ":month", prefix + ":marker");
        cleanupKeys.addAll(keys);
        return keys;
    }

    private Long reserve(List<String> keys, int capacity, int quota) {
        return redis.execute(reserveScript, keys, String.valueOf(capacity), String.valueOf(capacity),
                "1795406706000", "1", String.valueOf(quota), String.valueOf(quota), "120", "180");
    }

    private Long complete(List<String> keys, boolean success) {
        return redis.execute(completeScript, Arrays.asList(keys.get(3), keys.get(1), keys.get(2)),
                success ? "1" : "0");
    }

    private static DefaultRedisScript<Long> script(String path) {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource(path));
        script.setResultType(Long.class);
        return script;
    }
}
