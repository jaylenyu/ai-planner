package us.dateplanner.shared.region;

import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import us.dateplanner.shared.redis.RedisService;

/** alias-learning.service.ts 포팅. */
@Service
public class AliasLearningService {
    private static final Logger log = LoggerFactory.getLogger(AliasLearningService.class);

    private static final String ALIAS_LOG_PREFIX = "alias-log:";
    private static final String ALIAS_PREFIX = "alias:";
    private static final int PROMOTE_THRESHOLD = 5;
    private static final Duration LOG_TTL = Duration.ofSeconds(30L * 24 * 60 * 60); // 30일

    private final RedisService redis;
    private final RegionService regionService;

    public AliasLearningService(RedisService redis, RegionService regionService) {
        this.redis = redis;
        this.regionService = regionService;
    }

    /** onModuleInit */
    @PostConstruct
    void onInit() {
        loadPersistedAliases();
    }

    /** Redis에 저장된 승격된 alias를 RegionService 인메모리에 복원. */
    public void loadPersistedAliases() {
        if (!redis.isEnabled()) return;

        try {
            // KNOWN-DEFECT: Redis KEYS 는 O(N) 블로킹 명령 (원본과 동일하게 유지, 별도 PR에서 SCAN 으로 교체)
            Set<String> keys = redis.keys(ALIAS_PREFIX + "*");
            if (keys.isEmpty()) return;

            for (String key : keys) {
                Optional<String> canonical = redis.get(key);
                if (canonical.isEmpty() || canonical.get().isEmpty()) continue;
                String token = key.substring(ALIAS_PREFIX.length());
                regionService.addDynamicAlias(token, canonical.get());
            }

            log.info("동적 alias {}개 복원 완료", keys.size());
        } catch (RuntimeException err) {
            log.warn("alias 복원 실패: {}", err.getMessage());
        }
    }

    /** registry에 없는 토큰을 로깅. threshold 도달 시 자동 승격. fire-and-forget 용도. */
    public void logUnrecognized(java.util.List<String> tokens, String resolvedCanonical) {
        if (!redis.isEnabled() || tokens.isEmpty()) return;

        for (String token : tokens) {
            if (token == null || token.length() < 2) continue;

            try {
                String logKey = ALIAS_LOG_PREFIX + token;
                long count = redis.incrAndExpire(logKey, LOG_TTL);

                log.debug("alias 후보 기록: \"{}\" → {}회", token, count);

                if (count >= PROMOTE_THRESHOLD) {
                    promoteAlias(token, resolvedCanonical);
                }
            } catch (RuntimeException err) {
                log.warn("alias 로깅 실패 ({}): {}", token, err.getMessage());
            }
        }
    }

    private void promoteAlias(String token, String canonical) {
        String aliasKey = ALIAS_PREFIX + token;

        // 이미 승격된 alias는 덮어쓰지 않음 (first-write wins)
        Optional<String> existing = redis.get(aliasKey);
        if (existing.isPresent() && !existing.get().isEmpty()) return;

        redis.set(aliasKey, canonical);
        regionService.addDynamicAlias(token, canonical);

        log.info("alias 승격: \"{}\" → \"{}\" ({}회 이상)", token, canonical, PROMOTE_THRESHOLD);
    }
}
