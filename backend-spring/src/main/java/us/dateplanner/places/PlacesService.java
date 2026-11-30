package us.dateplanner.places;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import us.dateplanner.ai.model.PlaceResult;
import us.dateplanner.config.AppProperties;
import us.dateplanner.shared.redis.RedisService;
import us.dateplanner.shared.util.JsCodec;
import us.dateplanner.shared.util.JsText;

/**
 * places.service.ts 포팅. Naver 지역검색 / Kakao 키워드검색 / geocoding.
 * 캐시: L1 Caffeine(5분, 최대 500) + L2 Redis(장소 1시간, geocode 7일).
 * 변경점(허용): 외부 HTTP 호출에 connect/read timeout 추가.
 */
@Service
public class PlacesService {
    private static final Logger log = LoggerFactory.getLogger(PlacesService.class);

    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    static final Duration READ_TIMEOUT = Duration.ofSeconds(8);

    private static final Duration PLACES_TTL = Duration.ofHours(1);
    private static final Duration GEO_TTL = Duration.ofDays(7);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public record LatLng(double lat, double lng) {}

    private record HttpResult(int status, String body) {
        boolean ok() {
            return status >= 200 && status < 300;
        }
    }

    private final String clientId;
    private final String clientSecret;
    private final String kakaoRestApiKey;
    private final RedisService redis;
    private final RestClient http;
    private final LongConsumer sleeper;

    private final Cache<String, Boolean> rateLimitCache = newCache(); // 5분 TTL
    private final Cache<String, List<PlaceResult>> searchCache = newCache(); // 5분 TTL
    private volatile boolean naverUnauthorized = false; // 401 감지 시 geocoding 중단

    @Autowired
    public PlacesService(AppProperties props, RedisService redis) {
        this(
                props.naverSearch() == null ? "" : props.naverSearch().clientId(),
                props.naverSearch() == null ? "" : props.naverSearch().clientSecret(),
                props.kakaoRestApiKey(),
                redis,
                defaultRestClient(),
                PlacesService::sleepMillis);
    }

    PlacesService(
            String clientId,
            String clientSecret,
            String kakaoRestApiKey,
            RedisService redis,
            RestClient http,
            LongConsumer sleeper) {
        this.clientId = clientId == null ? "" : clientId;
        this.clientSecret = clientSecret == null ? "" : clientSecret;
        this.kakaoRestApiKey = kakaoRestApiKey == null ? "" : kakaoRestApiKey;
        this.redis = redis;
        this.http = http;
        this.sleeper = sleeper;
    }

    private static <V> Cache<String, V> newCache() {
        return Caffeine.newBuilder().maximumSize(500).expireAfterWrite(Duration.ofMinutes(5)).build();
    }

    static RestClient defaultRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT);
        factory.setReadTimeout(READ_TIMEOUT);
        return RestClient.builder().requestFactory(factory).build();
    }

    private static void sleepMillis(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 300 * (attempt + 1) * (Math.random() + 0.5) */
    private static double backoffMillis(int attempt) {
        return 300 * (attempt + 1) * (ThreadLocalRandom.current().nextDouble() + 0.5);
    }

    // ---- Redis (L2) ----

    private Optional<List<PlaceResult>> getCachedPlaces(String key) {
        if (!redis.isEnabled()) return Optional.empty();
        return redis.getJson(key, PlaceResult[].class).map(arr -> new ArrayList<>(Arrays.asList(arr)));
    }

    private void cachePlaces(String key, List<PlaceResult> value) {
        if (!redis.isEnabled()) return;
        redis.setJson(key, value, PLACES_TTL);
    }

    private Optional<LatLng> getCachedGeo(String key) {
        if (!redis.isEnabled()) return Optional.empty();
        return redis.getJson(key, LatLng.class);
    }

    private void cacheGeo(String key, LatLng value) {
        if (!redis.isEnabled()) return;
        redis.setJson(key, value, GEO_TTL);
    }

    // ---- HTTP ----

    private HttpResult get(URI uri, String... headers) {
        return http.get()
                .uri(uri)
                .headers(h -> {
                    for (int i = 0; i < headers.length; i += 2) h.set(headers[i], headers[i + 1]);
                })
                .exchange((req, res) -> new HttpResult(
                        res.getStatusCode().value(),
                        res.getStatusCode().is2xxSuccessful() ? res.bodyTo(String.class) : null));
    }

    // ---- public API ----

    public List<PlaceResult> searchNearby(String query, String type, int display) {
        if (clientId.isEmpty() || clientSecret.isEmpty()) {
            log.warn("Naver API 키 없음 — 빈 결과 반환 (query: {})", query);
            return List.of();
        }

        String cacheKey = "places:" + type + ":" + query + ":" + display;
        if (Boolean.TRUE.equals(rateLimitCache.getIfPresent(cacheKey))) {
            List<PlaceResult> cached = searchCache.getIfPresent(cacheKey);
            if (cached != null) {
                log.warn("429 상태 캐시 히트: {}", cacheKey);
                return cached;
            }
        }

        Optional<List<PlaceResult>> redisCached = getCachedPlaces(cacheKey);
        if (redisCached.isPresent()) {
            return redisCached.get();
        }

        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                URI uri = URI.create("https://openapi.naver.com/v1/search/local.json?query="
                        + JsCodec.encodeURIComponent(query) + "&display=" + display + "&sort=comment");
                HttpResult response =
                        get(uri, "X-Naver-Client-Id", clientId, "X-Naver-Client-Secret", clientSecret);

                if (!response.ok()) {
                    log.warn("Naver API 오류 {} (시도 {}/3) — (query: {})", response.status(), attempt + 1, query);
                    if (response.status() == 429) {
                        rateLimitCache.put(cacheKey, true);
                        double backoff = backoffMillis(attempt);
                        log.warn("429 감지, {}ms 후 재시도", JsText.toFixed(backoff, 0));
                        sleeper.accept((long) backoff);
                        continue;
                    } else {
                        return List.of();
                    }
                }

                JsonNode items = MAPPER.readTree(response.body()).get("items");
                if (items == null || !items.isArray() || items.isEmpty()) {
                    return List.of();
                }

                List<PlaceResult> places = new ArrayList<>();
                for (JsonNode item : items) {
                    PlaceResult p = new PlaceResult();
                    p.name = text(item, "title").replaceAll("<[^>]*>", "");
                    p.lat = JsCodec.parseInt(text(item, "mapy")) / 10_000_000;
                    p.lng = JsCodec.parseInt(text(item, "mapx")) / 10_000_000;
                    p.category = text(item, "category");
                    p.address = orElse(text(item, "roadAddress"), text(item, "address"));
                    p.link = text(item, "link");
                    p.source = "naver";
                    places.add(p);
                }

                searchCache.put(cacheKey, places);
                cachePlaces(cacheKey, places);
                return places;
            } catch (RuntimeException | java.io.IOException err) {
                log.warn("Naver API 요청 실패 — 빈 결과 반환 (query: {}): {}", query, err.toString());
                sleeper.accept(500); // 짧은 대기 후 재시도
            }
        }

        return List.of();
    }

    public List<PlaceResult> searchNearbyKakao(String query, double lat, double lng, int display) {
        if (kakaoRestApiKey.isEmpty()) {
            log.warn("Kakao REST API 키 없음 — 빈 결과 반환 (query: {})", query);
            return List.of();
        }

        String cacheKey = "kakao:" + query + ":" + JsText.toFixed(lat, 4) + ":" + JsText.toFixed(lng, 4) + ":" + display;
        Optional<List<PlaceResult>> redisCached = getCachedPlaces(cacheKey);
        if (redisCached.isPresent()) return redisCached.get();

        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                String params = "query=" + JsCodec.encodeFormValue(query)
                        + "&x=" + JsCodec.encodeFormValue(JsCodec.numberToString(lng))
                        + "&y=" + JsCodec.encodeFormValue(JsCodec.numberToString(lat))
                        + "&radius=5000"
                        + "&size=" + display;
                URI uri = URI.create("https://dapi.kakao.com/v2/local/search/keyword.json?" + params);
                HttpResult response = get(uri, "Authorization", "KakaoAK " + kakaoRestApiKey);

                if (!response.ok()) {
                    log.warn("Kakao API 오류 {} (시도 {}/2, query: {})", response.status(), attempt + 1, query);
                    if (response.status() == 429) {
                        sleeper.accept((long) backoffMillis(attempt));
                        continue;
                    }
                    return List.of();
                }

                JsonNode documents = MAPPER.readTree(response.body()).get("documents");
                List<PlaceResult> places = new ArrayList<>();
                if (documents != null && documents.isArray()) {
                    for (JsonNode item : documents) {
                        PlaceResult p = new PlaceResult();
                        p.name = text(item, "place_name");
                        p.lat = JsCodec.parseFloat(text(item, "y"));
                        p.lng = JsCodec.parseFloat(text(item, "x"));
                        p.category = text(item, "category_name");
                        p.address = orElse(text(item, "road_address_name"), text(item, "address_name"));
                        p.link = text(item, "place_url");
                        p.source = "kakao";
                        places.add(p);
                    }
                }

                cachePlaces(cacheKey, places);
                return places;
            } catch (RuntimeException | java.io.IOException err) {
                log.warn("Kakao API 요청 실패 (시도 {}/2, query: {}): {}", attempt + 1, query, err.toString());
                if (attempt < 1) {
                    sleeper.accept(500);
                }
            }
        }

        return List.of();
    }

    /**
     * 도시/지역명 geocoding: 행정 랜드마크를 순차 시도
     * 시청(시) → 군청(군) → 구청(구) → 터미널(시외버스) → 역(기차역) → plain.
     * 사업체가 아닌 정부기관/교통허브를 우선 검색해 정확한 도시 좌표 확보.
     * Note: regions.json 좌표가 있는 경우 extract-intent 에서 이 메서드를 호출하지 않음.
     *
     * @return 없으면 null
     */
    public LatLng geocodeCity(String name) {
        if (clientId.isEmpty() || clientSecret.isEmpty() || naverUnauthorized) {
            return null;
        }

        List<String> queries =
                List.of(name + "시청", name + "군청", name + "구청", name + "터미널", name + "역", name);

        for (String q : queries) {
            LatLng result = geocodeLocation(q);
            if (result != null) {
                log.info("geocodeCity: \"{}\" → \"{}\" ({},{})", name, q, JsText.toFixed(result.lat(), 4),
                        JsText.toFixed(result.lng(), 4));
                return result;
            }
            if (naverUnauthorized) break;
        }

        return null;
    }

    /** @return 없으면 null */
    public LatLng geocodeLocation(String keyword) {
        if (clientId.isEmpty() || clientSecret.isEmpty()) {
            return null;
        }

        String cacheKey = "geo:" + keyword;
        if (Boolean.TRUE.equals(rateLimitCache.getIfPresent(cacheKey))) {
            log.warn("429 상태 캐시 히트: {}", cacheKey);
            return null;
        }

        Optional<LatLng> cachedGeo = getCachedGeo(cacheKey);
        if (cachedGeo.isPresent()) return cachedGeo.get();

        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                URI uri = URI.create("https://openapi.naver.com/v1/search/local.json?query="
                        + JsCodec.encodeURIComponent(keyword) + "&display=1&sort=comment");
                HttpResult response =
                        get(uri, "X-Naver-Client-Id", clientId, "X-Naver-Client-Secret", clientSecret);

                if (!response.ok()) {
                    log.warn("Naver API 오류 {} (시도 {}/3) — (query: {})", response.status(), attempt + 1, keyword);
                    if (response.status() == 401) {
                        // 인증 오류는 재시도 이득이 적으므로 플래그 세팅 후 중단
                        naverUnauthorized = true;
                        return null;
                    }
                    if (response.status() == 429) {
                        rateLimitCache.put(cacheKey, true);
                        double backoff = backoffMillis(attempt);
                        log.warn("429 감지, {}ms 후 재시도", JsText.toFixed(backoff, 0));
                        sleeper.accept((long) backoff);
                        continue;
                    } else {
                        return null;
                    }
                }

                JsonNode items = MAPPER.readTree(response.body()).get("items");
                JsonNode item = items != null && items.isArray() && !items.isEmpty() ? items.get(0) : null;
                if (item == null) {
                    return null;
                }

                LatLng result = new LatLng(
                        JsCodec.parseInt(text(item, "mapy")) / 10_000_000,
                        JsCodec.parseInt(text(item, "mapx")) / 10_000_000);
                cacheGeo(cacheKey, result);
                return result;
            } catch (RuntimeException | java.io.IOException err) {
                log.warn("Naver 위치 검색 실패: {} ({})", keyword, err.toString());
                sleeper.accept(500);
            }
        }

        return null;
    }

    /** 문자열 필드. 없거나 null 이면 null (JS 의 undefined). */
    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    /** JS 의 `a || b` (문자열 truthiness) */
    private static String orElse(String a, String b) {
        return a != null && !a.isEmpty() ? a : b;
    }
}
