package com.example.learnweave.identity.security;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

/** Run with -Dauth.test.redis.port=<isolated Redis port>. Only UUID-scoped keys are deleted. */
@EnabledIfSystemProperty(named = "auth.test.redis.port", matches = "[0-9]+")
class RedisSessionStoreTest {
    LettuceConnectionFactory connection;
    StringRedisTemplate redis;
    RedisSessionStore store;
    String sid;

    @BeforeEach void setup() {
        connection = new LettuceConnectionFactory(new RedisStandaloneConfiguration("127.0.0.1",
                Integer.parseInt(System.getProperty("auth.test.redis.port"))));
        connection.afterPropertiesSet(); connection.start();
        redis = new StringRedisTemplate(connection);
        store = new RedisSessionStore(redis);
        sid = "test-" + UUID.randomUUID();
    }
    @AfterEach void cleanup() {
        try { redis.delete("identity:v1:session:" + sid); } finally { connection.destroy(); }
    }
    void create() { store.create(sid, "test-user", 0, "old", "csrf", Instant.now().plusSeconds(120)); }

    @Test void rotationPreservesExpiryAndRejectsReplayAndWrongBinding() {
        create();
        String expiry = store.read(sid).get("expiresAt");
        assertThat(store.rotate(sid, "old", "wrong", 0, "new")).isFalse();
        assertThat(store.rotate(sid, "old", "csrf", 1, "new")).isFalse();
        assertThat(store.rotate(sid, "old", "csrf", 0, "new")).isTrue();
        assertThat(store.rotate(sid, "old", "csrf", 0, "replay")).isFalse();
        assertThat(store.read(sid)).containsEntry("generation", "1").containsEntry("expiresAt", expiry)
                .containsEntry("refreshHash", "new");
        assertThat(redis.getExpire("identity:v1:session:" + sid)).isBetween(1L, 120L);
        store.delete(sid);
        assertThat(store.read(sid)).isEmpty();
    }

    @Test void concurrentRefreshHasExactlyOneWinner() throws Exception {
        create();
        try (var pool = Executors.newFixedThreadPool(8)) {
            var ready = new CountDownLatch(8);
            var start = new CountDownLatch(1);
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                String next = "new-" + i;
                results.add(pool.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) throw new TimeoutException();
                    return store.rotate(sid, "old", "csrf", 0, next);
                }));
            }
            try { assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue(); }
            finally { start.countDown(); }
            int winners = 0;
            for (var result : results) if (result.get(10, TimeUnit.SECONDS)) winners++;
            assertThat(winners).isEqualTo(1);
            assertThat(store.read(sid)).containsEntry("generation", "1");
        }
    }
}
