package us.dateplanner.auth;

import us.dateplanner.shared.redis.RedisService;

/** Real RedisService backed by its bounded in-memory store (the production behaviour without REDIS_HOST). */
final class FakeRedis {

    final RedisService mock = RedisService.inMemory(10_000);

    FakeRedis(boolean ignored) {}

    boolean has(String key) {
        return mock.get(key).isPresent();
    }

    String value(String key) {
        return mock.get(key).orElse(null);
    }

    long ttl(String key) {
        return mock.ttl(key);
    }
}
