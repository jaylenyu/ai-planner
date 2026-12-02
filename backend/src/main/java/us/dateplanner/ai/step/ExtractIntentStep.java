package us.dateplanner.ai.step;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import us.dateplanner.ai.model.ActivityIntent;
import us.dateplanner.ai.model.ActivitySlot;
import us.dateplanner.ai.model.IntentPayload;
import us.dateplanner.ai.model.ParsedInput;
import us.dateplanner.ai.model.PipelineContext;
import us.dateplanner.ai.model.RequestedCounts;
import us.dateplanner.ai.util.ActivityRegistry;
import us.dateplanner.ai.util.ActivityRegistry.ActivityDefinition;
import us.dateplanner.ai.util.LocationUtil;
import us.dateplanner.common.ApiException;
import us.dateplanner.places.PlacesService;
import us.dateplanner.places.PlacesService.LatLng;
import us.dateplanner.shared.region.AliasLearningService;
import us.dateplanner.shared.region.RegionRecord;
import us.dateplanner.shared.region.RegionService;
import us.dateplanner.shared.util.JsText;

/** extract-intent.step.ts 포팅. */
@Component
public class ExtractIntentStep {
    private static final Logger log = LoggerFactory.getLogger(ExtractIntentStep.class);

    // 최종 fallback 전용 — geocode가 모두 실패한 경우에만 사용
    private static final LatLng SEOUL_FALLBACK_COORDS = new LatLng(37.5665, 126.978);

    private record QueryDef(String query, String type) {}

    /** Object.entries 순서 = 삽입 순서 */
    private static final Map<String, QueryDef> ACTIVITY_QUERY_MAP = new LinkedHashMap<>();

    private static void q(String key, String query, String type) {
        ACTIVITY_QUERY_MAP.put(key, new QueryDef(query, type));
    }

    static {
        q("파스타", "파스타 이탈리안 레스토랑", "food");
        q("양식", "양식 레스토랑 스테이크", "food");
        q("한식", "한식 맛집", "food");
        q("일식", "일식 스시 라멘", "food");
        q("중식", "중식 중국집", "food");
        q("고기", "고기집 삼겹살 갈비", "food");
        q("해산물", "해산물 횟집 조개구이", "food");
        q("치킨", "치킨 맥주 치맥", "food");
        q("피자", "피자 레스토랑", "food");
        q("술", "분위기 좋은 바 이자카야", "food");
        q("맛집", "맛집 레스토랑", "food");
        q("저녁", "저녁식사 레스토랑", "food");
        q("점심", "점심 맛집", "food");
        q("브런치", "브런치 카페", "food");
        q("카페", "카페 디저트", "cafe");
        q("커피", "카페 커피숍", "cafe");
        q("디저트", "디저트 카페 케이크", "cafe");
        q("영화", "CGV 롯데시네마 메가박스 영화관", "activity");
        q("볼링", "볼링장", "activity");
        q("쇼핑", "쇼핑몰 백화점", "activity");
        q("노래방", "노래방 코인노래방", "activity");
        q("방탈출", "방탈출카페 방탈출", "activity");
        q("클라이밍", "클라이밍센터 볼더링", "activity");
        q("전시", "갤러리 전시관 미술관", "attraction");
        q("박물관", "박물관", "attraction");
        q("뮤지컬", "뮤지컬 공연장 연극", "attraction");
        q("산책", "공원 산책로", "rest");
        q("공원", "공원", "rest");
        q("한강", "한강공원 한강변", "rest");
        q("바다", "해변 바다", "rest");
        q("해변", "해변 바다", "rest");
        q("야경", "야경 전망대", "rest");
    }

    private static final Set<String> CAFE_PREFERENCE_BLOCKLIST = Set.of(
            "카페", "커피", "아메리카노", "에스프레소", "라떼", "밀크티", "버블티", "스무디", "주스", "에이드", "티", "차");

    private record TimeRange(String start, String end) {}

    private static final Map<String, TimeRange> TIME_MAP = Map.of(
            "morning", new TimeRange("09:00", "13:00"),
            "afternoon", new TimeRange("13:00", "18:00"),
            "evening", new TimeRange("18:00", "23:00"),
            "full-day", new TimeRange("10:00", "20:00"));

    private static final Map<String, String> TYPE_FALLBACK_LABELS =
            Map.of("food", "맛집", "cafe", "카페", "activity", "쇼핑", "attraction", "전시", "rest", "산책");

    private record ThemeBoost(String boost, List<String> applicableTypes) {}

    private static final Map<String, ThemeBoost> THEME_QUERY_BOOSTS = Map.of(
            "seaside", new ThemeBoost("바다 오션뷰", List.of("food", "cafe", "rest")),
            "nature", new ThemeBoost("자연 전망", List.of("cafe", "rest", "attraction")),
            "photo", new ThemeBoost("뷰 포토", List.of("cafe", "attraction", "rest")),
            "nightView", new ThemeBoost("야경 전망", List.of("rest", "cafe", "attraction")),
            "shopping", new ThemeBoost("쇼핑몰 백화점", List.of("activity")));

    private static final Pattern HANGUL_2_6 = Pattern.compile("[가-힣]{2,6}");
    private static final Pattern WS_RUN = Pattern.compile("[" + JsText.JS_WS_CLASS + "]+");

    private static String makeSlotId(int index) {
        return "slot-" + index;
    }

    private final PlacesService placesService;
    private final RegionService regionService;
    private final AliasLearningService aliasLearning;

    public ExtractIntentStep(
            PlacesService placesService, RegionService regionService, AliasLearningService aliasLearning) {
        this.placesService = placesService;
        this.regionService = regionService;
        this.aliasLearning = aliasLearning;
    }

    public void execute(PipelineContext ctx) {
        ctx.parsed.location = LocationUtil.normalizeLocation(ctx.parsed.location);

        ParsedInput parsed = ctx.parsed;

        RegionRecord registryRegion = regionService.getRegion(parsed.location);
        if (registryRegion != null && !"dong".equals(registryRegion.type) && !"landmark".equals(registryRegion.type)) {
            parsed.location = registryRegion.shortName;
        }

        Resolved baseResolved = resolveCoordsWithValidation(parsed.location, ctx.rawInput);
        String resolvedLocation = LocationUtil.normalizeLocation(baseResolved.resolvedLocation());

        if (ctx.unrecognizedLocationToken != null
                && !ctx.unrecognizedLocationToken.isEmpty()
                && !"서울".equals(resolvedLocation)) {
            // fire-and-forget (원본: void this.aliasLearning.logUnrecognized(...))
            List<String> tokens = List.of(ctx.unrecognizedLocationToken);
            CompletableFuture.runAsync(() -> {
                try {
                    aliasLearning.logUnrecognized(tokens, resolvedLocation);
                } catch (RuntimeException e) {
                    log.warn("alias 로깅 실패: {}", e.getMessage());
                }
            });
        }

        if (!resolvedLocation.equals(parsed.location)) {
            log.info("location 업데이트: \"{}\" → \"{}\"", parsed.location, resolvedLocation);
            parsed.location = resolvedLocation;
        }

        String searchLocation = resolvedLocation;
        LatLng coords = baseResolved.coords();
        String anchorArea = parsed.softConstraints != null ? parsed.softConstraints.anchorArea : null;
        if (anchorArea != null && !anchorArea.isEmpty() && !anchorArea.equals(resolvedLocation)) {
            Resolved anchorResolved = resolveCoordsWithValidation(anchorArea, ctx.rawInput);
            searchLocation = LocationUtil.normalizeLocation(anchorResolved.resolvedLocation());
            coords = anchorResolved.coords();
            log.info("검색 앵커 적용: {} → {}", resolvedLocation, searchLocation);
        }

        List<String> themes = parsed.themes != null ? parsed.themes : List.of();
        List<ActivitySlot> flow = parsed.flow;
        List<ActivityIntent> ordered;

        if (flow != null && flow.size() >= 2) {
            ordered = new ArrayList<>();
            for (ActivitySlot slot : flow) {
                ActivityIntent resolved = resolveFlowSlot(slot, searchLocation, parsed.preferences, themes);
                if (resolved != null) ordered.add(resolved);
            }

            ordered = applyRequestedCounts(
                    ordered, parsed.requestedCounts, searchLocation, parsed.preferences, themes, true);

            if (ordered.isEmpty()) {
                throw ApiException.badRequest("인식 가능한 활동이 없습니다.");
            }
            StringBuilder sb = new StringBuilder();
            for (ActivityIntent a : ordered) {
                if (sb.length() > 0) sb.append(" → ");
                sb.append(a.slotId).append(':').append(a.type);
                if (a.anchorMinutes != null) sb.append('@').append(a.anchorMinutes);
            }
            log.info("흐름 모드: {}", sb);
        } else {
            List<ActivityIntent> activities = new ArrayList<>();
            for (int idx = 0; idx < parsed.activities.size(); idx++) {
                ActivityIntent a = resolveLabeledActivity(
                        parsed.activities.get(idx), searchLocation, parsed.preferences, themes, makeSlotId(idx), true);
                if (a != null) activities.add(a);
            }

            activities = applyRequestedCounts(
                    activities, parsed.requestedCounts, searchLocation, parsed.preferences, themes, false);

            if (activities.isEmpty()) {
                throw ApiException.badRequest("인식 가능한 활동이 없습니다.");
            }

            ordered = orderByMode(activities, ctx.mode);
        }

        ordered = applyFillers(ordered, parsed, searchLocation, ctx.mode, themes);

        TimeRange times = TIME_MAP.get(parsed.timeOfDay);
        if (times == null) times = TIME_MAP.get("evening");

        IntentPayload intent = new IntentPayload();
        intent.location = resolvedLocation;
        intent.searchLocation = searchLocation;
        intent.lat = coords.lat();
        intent.lng = coords.lng();
        intent.mode = ctx.mode;
        intent.activities = ordered;
        intent.startTime = times.start();
        intent.endTime = times.end();
        ctx.intent = intent;

        StringBuilder sb = new StringBuilder();
        for (ActivityIntent a : ordered) {
            if (sb.length() > 0) sb.append(" → ");
            sb.append(a.slotId).append(':').append(a.type);
            if (a.subtype != null && !a.subtype.isEmpty()) sb.append(':').append(a.subtype);
        }
        log.info("의도 추출 완료: {} / {}", parsed.location, sb);
    }

    private record Resolved(LatLng coords, String resolvedLocation) {}

    private Resolved resolveCoordsWithValidation(String initialLocation, String rawInput) {
        RegionRecord regionRecord = regionService.getRegion(initialLocation);
        if (regionRecord != null
                && regionRecord.lat != null
                && regionRecord.lat != 0
                && regionRecord.lng != null
                && regionRecord.lng != 0) {
            log.info("regions.json 좌표 사용: {} ({},{})", initialLocation, JsText.toFixed(regionRecord.lat, 4),
                    JsText.toFixed(regionRecord.lng, 4));
            return new Resolved(new LatLng(regionRecord.lat, regionRecord.lng), initialLocation);
        }

        LatLng resolved = placesService.geocodeCity(initialLocation);
        if (resolved != null) {
            log.info("동적 좌표 해석: {} → {},{}", initialLocation, resolved.lat(), resolved.lng());
            return new Resolved(resolved, initialLocation);
        }

        Matcher m = HANGUL_2_6.matcher(rawInput);
        while (m.find()) {
            String candidate = m.group();
            if (LocationUtil.LOCATION_STOP_WORDS.contains(candidate)) continue;

            String normalized = regionService.normalize(candidate);
            if (normalized == null) continue;

            LatLng geoResult = placesService.geocodeCity(normalized);
            if (geoResult != null) {
                log.warn("location 재해석: \"{}\" → \"{}\" ({},{})", initialLocation, normalized, geoResult.lat(),
                        geoResult.lng());
                return new Resolved(geoResult, normalized);
            }
        }

        log.warn("좌표 해석 실패, 서울로 fallback: {}", initialLocation);
        return new Resolved(SEOUL_FALLBACK_COORDS, "서울");
    }

    private static final List<String> COUNT_TYPES = List.of("food", "cafe", "activity", "attraction", "rest");

    private List<ActivityIntent> applyRequestedCounts(
            List<ActivityIntent> activities,
            RequestedCounts requestedCounts,
            String location,
            List<String> preferences,
            List<String> themes,
            boolean orderLocked) {
        if (requestedCounts == null) return activities;

        List<ActivityIntent> next = new ArrayList<>(activities);
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ActivityIntent activity : next) {
            counts.merge(activity.type, 1, Integer::sum);
        }

        // JS Object.entries(requestedCounts): 키가 처음 대입된 순서
        Collection<String> types = requestedCounts.order.isEmpty()
                ? COUNT_TYPES.stream().filter(t -> requestedCounts.get(t) != null).toList()
                : requestedCounts.order;
        for (String type : types) {
            int requested = requestedCounts.get(type);
            int current = counts.getOrDefault(type, 0);
            for (int index = current; index < requested; index++) {
                next.add(createTypeIntent(type, location, preferences, themes, makeSlotId(next.size()), true, orderLocked));
            }
        }

        return next;
    }

    private List<ActivityIntent> applyFillers(
            List<ActivityIntent> ordered, ParsedInput parsed, String location, String mode, List<String> themes) {
        List<String> fillerLabels = resolveFillers(parsed, mode);
        int minCount = "trip".equals(mode) ? 4 : 3;
        Set<String> existingTypes = new LinkedHashSet<>();
        for (ActivityIntent a : ordered) existingTypes.add(a.type);

        for (String filler : fillerLabels) {
            if (ordered.size() >= minCount) break;
            ActivityIntent resolved = resolveLabeledActivity(
                    filler, location, parsed.preferences, themes, makeSlotId(ordered.size()), false);
            if (resolved == null) continue;
            if ("rest".equals(resolved.type)
                    && parsed.softConstraints != null
                    && Boolean.TRUE.equals(parsed.softConstraints.indoorOnly)) {
                continue;
            }
            if (!existingTypes.contains(resolved.type)) {
                ordered.add(resolved);
                existingTypes.add(resolved.type);
                log.info("[자동 추가] {} ({})", filler, resolved.type);
            }
        }

        return ordered;
    }

    private List<String> resolveFillers(ParsedInput parsed, String mode) {
        boolean shoppingPreferred = parsed.themes != null && parsed.themes.contains("shopping");
        boolean nightViewPreferred = parsed.themes != null && parsed.themes.contains("nightView");
        boolean indoorOnly = parsed.softConstraints != null && Boolean.TRUE.equals(parsed.softConstraints.indoorOnly);

        List<String> fillers;
        String strategy = parsed.fillerStrategy == null ? "" : parsed.fillerStrategy;
        switch (strategy) {
            case "food-heavy" -> fillers = new ArrayList<>(List.of("맛집", "카페", "맛집", "산책"));
            case "cafe-heavy" -> fillers = new ArrayList<>(List.of("카페", "맛집", "산책", "전시"));
            case "active" -> fillers = new ArrayList<>(List.of("쇼핑", "맛집", "카페", "볼링"));
            case "calm" -> fillers = new ArrayList<>(List.of("카페", "전시", "산책", "맛집"));
            default -> fillers = "trip".equals(mode)
                    ? new ArrayList<>(List.of("맛집", "카페", "산책", "전시"))
                    : new ArrayList<>(List.of("카페", "산책", "맛집"));
        }

        if (shoppingPreferred && !fillers.contains("쇼핑")) {
            fillers.add(0, "쇼핑");
        }
        if (nightViewPreferred && !fillers.contains("야경")) {
            fillers.add("야경");
        }
        if (indoorOnly) {
            List<String> outdoor = List.of("산책", "공원", "한강", "바다", "야경");
            fillers = new ArrayList<>(fillers.stream().filter(label -> !outdoor.contains(label)).toList());
            if (!fillers.contains("전시")) fillers.add("전시");
            if (!fillers.contains("영화")) fillers.add("영화");
        }
        return fillers;
    }

    private ActivityIntent resolveFlowSlot(
            ActivitySlot slot, String location, List<String> preferences, List<String> themes) {
        Resolution resolved = resolveActivity(slot.slotQuery, location, preferences, slot.type, true);
        if (resolved == null) return null;
        ActivityIntent a = new ActivityIntent();
        a.type = resolved.type();
        a.slotId = slot.slotId;
        a.slotQuery = slot.slotQuery;
        a.subtype = slot.subtype != null ? slot.subtype : resolved.subtype();
        a.anchorMinutes = slot.anchorMinutes;
        a.orderLocked = true;
        a.required = true;
        a.naverQuery = applyThemeBoosts(resolved.naverQuery(), slot.type, themes);
        return a;
    }

    private ActivityIntent createTypeIntent(
            String type,
            String location,
            List<String> preferences,
            List<String> themes,
            String slotId,
            boolean required,
            boolean orderLocked) {
        String label = TYPE_FALLBACK_LABELS.get(type);
        Resolution resolved = resolveActivity(label, location, preferences, type, false);
        if (resolved == null) {
            throw ApiException.badRequest("기본 활동 생성 실패: " + type);
        }
        ActivityIntent a = new ActivityIntent();
        a.type = resolved.type();
        a.slotId = slotId;
        a.slotQuery = label;
        a.subtype = resolved.subtype();
        a.required = required;
        a.orderLocked = orderLocked;
        a.naverQuery = applyThemeBoosts(resolved.naverQuery(), type, themes);
        return a;
    }

    private ActivityIntent resolveLabeledActivity(
            String activity,
            String location,
            List<String> preferences,
            List<String> themes,
            String slotId,
            boolean required) {
        Resolution resolved = resolveActivity(activity, location, preferences, null, false);
        if (resolved == null) return null;
        ActivityIntent a = new ActivityIntent();
        a.type = resolved.type();
        a.slotId = slotId;
        a.slotQuery = activity;
        a.subtype = resolved.subtype();
        a.required = required;
        a.orderLocked = false;
        a.naverQuery = applyThemeBoosts(resolved.naverQuery(), resolved.type(), themes);
        return a;
    }

    private String applyThemeBoosts(String query, String type, List<String> themes) {
        if (themes.isEmpty()) return query;

        List<String> boosts = new ArrayList<>();
        for (String theme : themes) {
            ThemeBoost entry = THEME_QUERY_BOOSTS.get(theme);
            if (entry != null && entry.applicableTypes().contains(type)) boosts.add(entry.boost());
        }

        if (boosts.isEmpty()) return query;

        List<String> deduped = new ArrayList<>(new LinkedHashSet<>(boosts));
        return JsText.trim(query + " " + String.join(" ", deduped));
    }

    private record Resolution(String type, String naverQuery, String subtype) {}

    private Resolution resolveActivity(
            String activity, String location, List<String> preferences, String typeHint, boolean explicitSlotQuery) {
        String preferredFoodQuery =
                explicitSlotQuery || "food".equals(typeHint) ? null : resolvePreferredFoodQuery(preferences);

        String subtype = ActivityRegistry.resolveActivitySubtype(activity);
        ActivityDefinition definition = subtype != null ? ActivityRegistry.getActivityDefinition(subtype) : null;
        if (definition != null) {
            List<String> queries = ActivityRegistry.buildActivityQueries(location, definition.subtype(), null);
            String primaryQuery = !queries.isEmpty() ? queries.get(0) : location + " " + definition.label();
            return new Resolution(typeHint != null ? typeHint : definition.type(), primaryQuery, definition.subtype());
        }

        QueryDef exactDef = ACTIVITY_QUERY_MAP.get(activity);
        if (exactDef != null) {
            return new Resolution(
                    exactDef.type(),
                    "food".equals(exactDef.type()) && preferredFoodQuery != null
                            ? location + " " + preferredFoodQuery
                            : location + " " + exactDef.query(),
                    null);
        }

        for (Map.Entry<String, QueryDef> e : ACTIVITY_QUERY_MAP.entrySet()) {
            String key = e.getKey();
            QueryDef val = e.getValue();
            if (activity.contains(key) || key.contains(activity)) {
                String type = typeHint != null ? typeHint : val.type();
                return new Resolution(
                        type,
                        "food".equals(type) && preferredFoodQuery != null
                                ? location + " " + preferredFoodQuery
                                : location + " " + val.query(),
                        null);
            }
        }

        if (typeHint != null) {
            return new Resolution(typeHint, JsText.trim(location + " " + activity), null);
        }

        return new Resolution(
                "food", location + " " + (preferredFoodQuery != null ? preferredFoodQuery : activity) + " 맛집", null);
    }

    /** @return 없으면 null */
    private String resolvePreferredFoodQuery(List<String> preferences) {
        for (String preference : preferences) {
            QueryDef exact = ACTIVITY_QUERY_MAP.get(preference);
            if (exact != null && "food".equals(exact.type())) {
                return exact.query();
            }

            for (Map.Entry<String, QueryDef> e : ACTIVITY_QUERY_MAP.entrySet()) {
                if (!"food".equals(e.getValue().type())) continue;
                if (preference.contains(e.getKey()) || e.getKey().contains(preference)) {
                    return e.getValue().query();
                }
            }

            String normalized = JsText.trim(WS_RUN.matcher(preference).replaceAll(""));
            if (!normalized.isEmpty() && !CAFE_PREFERENCE_BLOCKLIST.contains(normalized)) {
                return normalized;
            }
        }

        return null;
    }

    private List<ActivityIntent> orderByMode(List<ActivityIntent> activities, String mode) {
        List<String> typeOrder = "date".equals(mode)
                ? List.of("food", "activity", "cafe", "attraction", "rest")
                : List.of("activity", "attraction", "food", "cafe", "rest");
        List<ActivityIntent> sorted = new ArrayList<>(activities);
        sorted.sort((a, b) -> typeOrder.indexOf(a.type) - typeOrder.indexOf(b.type));
        return sorted;
    }
}
