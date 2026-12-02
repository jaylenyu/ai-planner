package us.dateplanner.ai.step;

import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import us.dateplanner.ai.model.ActivityIntent;
import us.dateplanner.ai.model.IntentPayload;
import us.dateplanner.ai.model.PipelineContext;
import us.dateplanner.ai.model.PlaceResult;
import us.dateplanner.ai.util.ActivityRegistry;
import us.dateplanner.ai.util.ActivityRegistry.ActivityDefinition;
import us.dateplanner.common.ApiException;
import us.dateplanner.places.PlacesService;
import us.dateplanner.shared.util.JsText;

/** search-places.step.ts 포팅. */
@Component
public class SearchPlacesStep {
    private static final Logger log = LoggerFactory.getLogger(SearchPlacesStep.class);

    private static final Map<String, String> FALLBACK_QUERIES = Map.of(
            "attraction", "관광지 명소 볼거리",
            "rest", "공원 산책",
            "activity", "체험 놀거리",
            "cafe", "카페",
            "food", "맛집");

    private static final int MAX_RESULTS_PER_SOURCE = 10;
    private static final int MAX_MERGED_RESULTS = 20;
    private static final int MAX_QUERY_CONCURRENCY = 3;
    private static final Set<String> GENERIC_FOOD_SLOT_QUERIES = Set.of(
            "맛집", "한식", "일식", "중식", "양식", "고기", "해산물", "치킨", "저녁 맛집", "점심 맛집", "브런치 카페");

    private final PlacesService placesService;
    /** Promise.all 에 해당하는 병렬 호출용 (I/O 대기 전용이므로 가상 스레드) */
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public SearchPlacesStep(PlacesService placesService) {
        this.placesService = placesService;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }

    private static boolean isMovieSlot(ActivityIntent activity) {
        String text = JsText.removeWhitespace(
                (activity.slotQuery != null ? activity.slotQuery : "") + " " + activity.naverQuery);
        return text.contains("영화");
    }

    private static String normalizePlaceKey(String name) {
        return JsText.squashLower(name);
    }

    public void execute(PipelineContext ctx) {
        IntentPayload intent = ctx.intent;
        ctx.rawPlaces = new LinkedHashMap<>();
        List<String> preferences = ctx.parsed != null && ctx.parsed.preferences != null ? ctx.parsed.preferences : List.of();

        for (ActivityIntent activity : intent.activities) {
            List<String> queries = buildQueries(activity, intent.searchLocation, preferences);
            int display = activity.subtype != null && !activity.subtype.isEmpty()
                    ? ActivityRegistry.getActivitySearchDisplay(activity.subtype)
                    : isMovieSlot(activity) ? 8 : MAX_RESULTS_PER_SOURCE;
            SearchResult sr = searchQueries(queries, activity, intent, display);

            List<PlaceResult> dedupedNaver = mergeSources(sr.naverMerged(), List.of());
            List<PlaceResult> dedupedKakao = mergeSources(List.of(), sr.kakaoMerged());
            List<PlaceResult> merged = mergeSources(dedupedNaver, dedupedKakao);

            ctx.rawPlaces.put(activity.slotId, merged);

            StringBuilder placeLog = new StringBuilder();
            for (int i = 0; i < merged.size(); i++) {
                PlaceResult p = merged.get(i);
                if (i > 0) placeLog.append('\n');
                placeLog.append("  ").append(i + 1).append(". ").append(p.name).append(" (").append(p.address)
                        .append(") [").append(p.source != null ? p.source : "unknown").append(']');
            }
            if (merged.isEmpty()) placeLog.append("  (결과 없음)");
            log.info("[{} {}] 통합 {}개 (Naver {}, Kakao {}): {}{}\n{}", activity.slotId, activity.type, merged.size(),
                    dedupedNaver.size(), dedupedKakao.size(), queries.get(0),
                    queries.size() > 1 ? " [menu queries +" + (queries.size() - 1) + "]" : "", placeLog);
        }

        long total = ctx.rawPlaces.values().stream().mapToLong(List::size).sum();
        if (total == 0) {
            throw ApiException.badRequest("해당 지역에서 장소를 찾지 못했습니다. 다른 지역이나 활동을 입력해보세요.");
        }
    }

    private record QueryResult(List<PlaceResult> naverPlaces, List<PlaceResult> kakaoPlaces) {}

    private record SearchResult(List<PlaceResult> naverMerged, List<PlaceResult> kakaoMerged) {}

    private SearchResult searchQueries(List<String> queries, ActivityIntent activity, IntentPayload intent, int display) {
        QueryResult[] queryResults = new QueryResult[queries.size()];

        for (int start = 0; start < queries.size(); start += MAX_QUERY_CONCURRENCY) {
            int batchEnd = Math.min(start + MAX_QUERY_CONCURRENCY, queries.size());
            List<CompletableFuture<Void>> batch = new ArrayList<>();
            for (int i = start; i < batchEnd; i++) {
                final int slot = i;
                String query = queries.get(i);
                batch.add(CompletableFuture.runAsync(() -> {
                    CompletableFuture<List<PlaceResult>> naver = CompletableFuture.supplyAsync(
                            () -> searchNaverPlaces(query, activity.type, intent, display), executor);
                    CompletableFuture<List<PlaceResult>> kakao = CompletableFuture.supplyAsync(
                            () -> placesService.searchNearbyKakao(query, intent.lat, intent.lng, display), executor);
                    queryResults[slot] = new QueryResult(naver.join(), kakao.join());
                }, executor));
            }
            try {
                CompletableFuture.allOf(batch.toArray(new CompletableFuture[0])).join();
            } catch (CompletionException e) {
                if (e.getCause() instanceof RuntimeException re) throw re;
                throw e;
            }
        }

        List<PlaceResult> naverMerged = new ArrayList<>();
        List<PlaceResult> kakaoMerged = new ArrayList<>();
        for (QueryResult result : queryResults) {
            if (result == null) continue;
            naverMerged.addAll(result.naverPlaces());
            kakaoMerged.addAll(result.kakaoPlaces());
        }

        return new SearchResult(naverMerged, kakaoMerged);
    }

    private List<String> buildQueries(ActivityIntent activity, String location, List<String> preferences) {
        ActivityDefinition definition = ActivityRegistry.getActivityDefinition(activity.subtype);
        if (definition != null) {
            return ActivityRegistry.buildActivityQueries(location, definition.subtype(), activity.naverQuery);
        }

        if (isMovieSlot(activity)) {
            return List.of(
                    activity.naverQuery,
                    location + " 영화관",
                    location + " CGV",
                    location + " 메가박스",
                    location + " 롯데시네마");
        }

        if (!"food".equals(activity.type) || preferences.isEmpty()) {
            return List.of(activity.naverQuery);
        }

        if (Boolean.TRUE.equals(activity.orderLocked)) {
            return List.of(activity.naverQuery);
        }

        if (activity.slotQuery != null
                && !activity.slotQuery.isEmpty()
                && !GENERIC_FOOD_SLOT_QUERIES.contains(activity.slotQuery)) {
            return List.of(activity.naverQuery);
        }

        Set<String> all = new LinkedHashSet<>();
        for (String keyword : preferences) {
            all.add(location + " " + keyword);
            all.add(location + " " + keyword + " 맛집");
        }
        all.add(activity.naverQuery);
        return new ArrayList<>(all);
    }

    private List<PlaceResult> searchNaverPlaces(String query, String activityType, IntentPayload intent, int display) {
        List<PlaceResult> results = placesService.searchNearby(query, activityType, display);

        if (results.isEmpty()) {
            String fallbackQ = FALLBACK_QUERIES.get(activityType);
            if (fallbackQ != null) {
                String retryQuery = intent.searchLocation + " " + fallbackQ;
                List<PlaceResult> retry = placesService.searchNearby(retryQuery, activityType, display);
                if (!retry.isEmpty()) {
                    results = retry;
                    log.warn("[{}] 폴백 검색어로 재시도: {}", activityType, retryQuery);
                }
            }
        }

        return results;
    }

    private List<PlaceResult> mergeSources(List<PlaceResult> naverPlaces, List<PlaceResult> aiPlaces) {
        List<PlaceResult> merged = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        int maxLength = Math.max(naverPlaces.size(), aiPlaces.size());
        for (int i = 0; i < maxLength && merged.size() < MAX_MERGED_RESULTS; i++) {
            if (i < naverPlaces.size()) pushIfNew(merged, seen, naverPlaces.get(i));
            if (i < aiPlaces.size()) pushIfNew(merged, seen, aiPlaces.get(i));
        }

        return merged.size() > MAX_MERGED_RESULTS ? new ArrayList<>(merged.subList(0, MAX_MERGED_RESULTS)) : merged;
    }

    private static void pushIfNew(List<PlaceResult> merged, Set<String> seen, PlaceResult place) {
        String key = normalizePlaceKey(place.name);
        if (!seen.add(key)) return;
        merged.add(place);
    }
}
