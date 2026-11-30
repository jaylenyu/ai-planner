package us.dateplanner.ai.step;

import static us.dateplanner.ai.util.ActivityRegistry.getActivityBrandBonus;
import static us.dateplanner.ai.util.ActivityRegistry.getActivitySubtypeMatchBonus;
import static us.dateplanner.ai.util.ActivityRegistry.isStrictActivitySubtype;
import static us.dateplanner.ai.util.ActivityRegistry.matchesActivityPlace;
import static us.dateplanner.ai.util.PlaceDiversityUtil.getChainBrand;
import static us.dateplanner.ai.util.PlaceDiversityUtil.normalizePlaceKey;
import static us.dateplanner.shared.util.Haversine.haversine;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import us.dateplanner.ai.model.ActivityIntent;
import us.dateplanner.ai.model.DiversityHistory;
import us.dateplanner.ai.model.IntentPayload;
import us.dateplanner.ai.model.PipelineContext;
import us.dateplanner.ai.model.PlaceResult;
import us.dateplanner.shared.util.JsText;

/** select-candidates.step.ts 포팅. 상태를 갖지 않으므로 싱글톤으로 써도 안전하다. */
public class SelectCandidatesStep {
    private static final Logger log = LoggerFactory.getLogger(SelectCandidatesStep.class);

    private static final int MAX_CANDIDATES_PER_SLOT = 5;

    private static final List<String> CAFE_KEYWORDS = List.of(
            "카페", "커피", "디저트", "베이커리", "빵집", "케이크", "아이스크림", "주스", "스무디", "티", "라떼", "에이드");

    private static final List<String> FOOD_KEYWORDS = List.of(
            "식당", "맛집", "한식", "중식", "일식", "양식", "고기", "해장국", "국밥", "감자탕", "설렁탕", "탕", "찌개",
            "전골", "파스타", "피자", "치킨", "버거", "스테이크", "초밥", "회", "스시", "라멘", "분식", "곱창", "막창",
            "갈비", "삼겹살", "백반", "한정식", "국수", "이자카야", "술집", "와인바", "펍");

    private record ScoredEntry(PlaceResult place, double distance, double score) {}

    private record ScoreOptions(boolean chainPenalty, boolean compactRoute, DiversityHistory diversityHistory) {}

    /** JS 비교자 `a - b || ...` 의 부호만 취하는 동작 (NaN/0 은 0). */
    private static int sign(double d) {
        return d > 0 ? 1 : d < 0 ? -1 : 0;
    }

    private static int byScoreThenDistance(ScoredEntry a, ScoredEntry b) {
        int s = sign(b.score() - a.score());
        if (s != 0) return s;
        return sign(a.distance() - b.distance());
    }

    private static double scoreCandidate(
            PlaceResult place, double distanceKm, String mode, List<String> preferences, ScoreOptions options) {
        double base = "naver".equals(place.source) || "kakao".equals(place.source) ? 1 : 0.85;
        double divisor = options.compactRoute() ? ("date".equals(mode) ? 2 : 3) : ("date".equals(mode) ? 4 : 6);
        double distancePenalty = distanceKm / divisor;
        double linkBonus = place.link != null && !place.link.isEmpty() ? 0.02 : 0;
        double preferenceBonus = 0;
        for (String keyword : preferences) {
            String normalized = JsText.squashLower(keyword);
            String name = JsText.squashLower(place.name);
            String category = JsText.squashLower(place.category);
            String address = JsText.squashLower(place.address);

            if (normalized.isEmpty()) continue;
            if (name.contains(normalized)) preferenceBonus = preferenceBonus + 0.8;
            else if (category.contains(normalized)) preferenceBonus = preferenceBonus + 0.45;
            else if (address.contains(normalized)) preferenceBonus = preferenceBonus + 0.2;
        }
        double chainPenalty = options.chainPenalty() && getChainBrand(place.name) != null ? 0.5 : 0;
        String placeKey = normalizePlaceKey(place.name);
        int repeatCount = options.diversityHistory() == null
                ? 0
                : options.diversityHistory().placeCounts.getOrDefault(placeKey, 0);
        double repeatPenalty = repeatCount > 0 ? Math.min(2.5, 1.5 + (repeatCount - 1) * 0.25) : 0;
        String chainBrand = getChainBrand(place.name);
        double chainRepeatPenalty = chainBrand != null
                        && options.diversityHistory() != null
                        && options.diversityHistory().chainCounts.getOrDefault(chainBrand, 0) > 0
                ? 0.6
                : 0;

        return base + linkBonus + preferenceBonus - distancePenalty - chainPenalty - repeatPenalty - chainRepeatPenalty;
    }

    private static String joinedPlaceText(PlaceResult place) {
        return JsText.squashLower(place.name + " " + place.category + " " + place.address);
    }

    private static boolean containsAny(String text, List<String> keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) return true;
        }
        return false;
    }

    private static boolean isCafeLike(PlaceResult place) {
        return containsAny(joinedPlaceText(place), CAFE_KEYWORDS);
    }

    private static boolean isFoodLike(PlaceResult place) {
        return containsAny(joinedPlaceText(place), FOOD_KEYWORDS);
    }

    private static double estimateSpreadKm(List<PlaceResult> places) {
        if (places.size() < 2) return 0;

        double minLat = places.get(0).lat;
        double maxLat = places.get(0).lat;
        double minLng = places.get(0).lng;
        double maxLng = places.get(0).lng;

        for (PlaceResult place : places) {
            minLat = Math.min(minLat, place.lat);
            maxLat = Math.max(maxLat, place.lat);
            minLng = Math.min(minLng, place.lng);
            maxLng = Math.max(maxLng, place.lng);
        }

        return haversine(minLat, minLng, maxLat, maxLng);
    }

    private ScoredEntry pickFromTopBand(List<ScoredEntry> scored, PipelineContext ctx) {
        if (scored.isEmpty()) return null;

        List<ScoredEntry> sorted = new ArrayList<>(scored);
        sorted.sort(SelectCandidatesStep::byScoreThenDistance);
        double topScore = sorted.get(0).score();
        List<ScoredEntry> topBand = new ArrayList<>();
        for (int index = 0; index < sorted.size(); index++) {
            ScoredEntry entry = sorted.get(index);
            if (index == 0) {
                topBand.add(entry);
                continue;
            }
            if (index >= 4) continue;
            if (topScore - entry.score() <= 0.35) topBand.add(entry);
        }

        if (topBand.size() == 1) return topBand.get(0);

        double[] weights = new double[topBand.size()];
        double totalWeight = 0;
        for (int i = 0; i < topBand.size(); i++) {
            weights[i] = Math.max(0.05, 1 + topBand.get(i).score() - (topScore - 0.35));
            totalWeight = totalWeight + weights[i];
        }
        double cursor = ctx.rand() * totalWeight;

        for (int i = 0; i < topBand.size(); i++) {
            cursor -= weights[i];
            if (cursor <= 0) return topBand.get(i);
        }

        return topBand.get(topBand.size() - 1);
    }

    private List<ScoredEntry> buildCandidatePool(List<ScoredEntry> scored, PipelineContext ctx) {
        List<ScoredEntry> sorted = new ArrayList<>(scored);
        sorted.sort(SelectCandidatesStep::byScoreThenDistance);
        List<ScoredEntry> picked = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        ScoredEntry first = pickFromTopBand(sorted, ctx);
        if (first == null && !sorted.isEmpty()) first = sorted.get(0);
        pushIfNew(first, picked, seen);
        for (ScoredEntry entry : sorted) {
            if (picked.size() >= MAX_CANDIDATES_PER_SLOT) break;
            pushIfNew(entry, picked, seen);
        }

        return picked;
    }

    private static void pushIfNew(ScoredEntry entry, List<ScoredEntry> picked, Set<String> seen) {
        if (entry == null) return;
        String key = normalizePlaceKey(entry.place().name);
        if (!seen.add(key)) return;
        entry.place().score = entry.score();
        picked.add(entry);
    }

    private static void addStrictHint(PipelineContext ctx, ActivityIntent activity) {
        if (ctx.unsupportedHints == null) ctx.unsupportedHints = new ArrayList<>();
        String label = activity.slotQuery != null ? activity.slotQuery : "활동";
        String message = label + "에 맞는 장소를 찾지 못해 추천에서 제외됐습니다.";
        if (!ctx.unsupportedHints.contains(message)) {
            ctx.unsupportedHints.add(message);
        }
    }

    public void execute(PipelineContext ctx) {
        IntentPayload intent = ctx.intent;
        Map<String, List<PlaceResult>> rawPlaces = ctx.rawPlaces;
        List<String> preferences = ctx.parsed != null && ctx.parsed.preferences != null
                ? ctx.parsed.preferences
                : List.of();
        boolean compactRoute = ctx.parsed != null
                && ctx.parsed.softConstraints != null
                && ctx.parsed.softConstraints.compactRoute != null
                && ctx.parsed.softConstraints.compactRoute;
        boolean chainPenalty =
                ctx.parsed != null && ctx.parsed.chainPenalty != null && ctx.parsed.chainPenalty;
        boolean locked = false;
        for (ActivityIntent activity : intent.activities) {
            if (Boolean.TRUE.equals(activity.orderLocked)) {
                locked = true;
                break;
            }
        }
        ctx.candidates = new LinkedHashMap<>();

        // Object.values(rawPlaces).flat() — 삽입 순서 유지
        List<PlaceResult> allPlaces = new ArrayList<>();
        for (List<PlaceResult> list : rawPlaces.values()) allPlaces.addAll(list);

        double baseCenterLat = intent.lat;
        double baseCenterLng = intent.lng;
        if (allPlaces.size() >= 3) {
            double sumLat = 0;
            double sumLng = 0;
            for (PlaceResult p : allPlaces) sumLat = sumLat + p.lat;
            for (PlaceResult p : allPlaces) sumLng = sumLng + p.lng;
            double meanLat = sumLat / allPlaces.size();
            double meanLng = sumLng / allPlaces.size();
            record WithDist(PlaceResult place, double distance) {}
            List<WithDist> withDist = new ArrayList<>();
            for (PlaceResult p : allPlaces) {
                withDist.add(new WithDist(p, haversine(meanLat, meanLng, p.lat, p.lng)));
            }
            withDist.sort((a, b) -> sign(a.distance() - b.distance()));
            int keep = Math.max(3, (int) Math.floor(withDist.size() * 0.8));
            List<WithDist> trimmed = withDist.subList(0, Math.min(keep, withDist.size()));
            double tSumLat = 0;
            double tSumLng = 0;
            for (WithDist e : trimmed) tSumLat = tSumLat + e.place().lat;
            for (WithDist e : trimmed) tSumLng = tSumLng + e.place().lng;
            double tLat = tSumLat / trimmed.size();
            double tLng = tSumLng / trimmed.size();
            double driftKm = haversine(intent.lat, intent.lng, tLat, tLng);
            double threshold = "date".equals(intent.mode) ? 3 : 5;
            if (driftKm > threshold) {
                log.warn("유효 중심 보정: intent({},{}) → centroid({},{}) (drift {}km)",
                        JsText.toFixed(intent.lat, 4), JsText.toFixed(intent.lng, 4),
                        JsText.toFixed(tLat, 4), JsText.toFixed(tLng, 4), JsText.toFixed(driftKm, 2));
                baseCenterLat = tLat;
                baseCenterLng = tLng;
            }
        }

        double spreadKm = estimateSpreadKm(allPlaces);
        boolean wideRegion = spreadKm > 12;
        boolean isDate = "date".equals(intent.mode);
        int[] radiusSteps = wideRegion
                ? (isDate ? new int[] {5, 10, 20} : new int[] {5, 10, 20, 30})
                : (isDate ? new int[] {3, 5} : new int[] {3, 5, 10});

        if (wideRegion) {
            StringBuilder steps = new StringBuilder();
            for (int i = 0; i < radiusSteps.length; i++) {
                if (i > 0) steps.append('→');
                steps.append(radiusSteps[i]);
            }
            log.info("넓은 지역 감지: spread {}km, radius {}km", JsText.toFixed(spreadKm, 2), steps);
        }

        double currentCenterLat = baseCenterLat;
        double currentCenterLng = baseCenterLng;
        boolean dynamicCenter = locked || compactRoute;

        for (ActivityIntent activity : intent.activities) {
            List<PlaceResult> places = rawPlaces.get(activity.slotId);
            if (places == null) places = List.of();
            if (places.isEmpty()) {
                if (isStrictActivitySubtype(activity.subtype)) {
                    addStrictHint(ctx, activity);
                }
                continue;
            }

            double centerLat = dynamicCenter ? currentCenterLat : baseCenterLat;
            double centerLng = dynamicCenter ? currentCenterLng : baseCenterLng;

            List<PlaceResult> filtered = new ArrayList<>();
            int usedRadius = radiusSteps[0];
            for (int radius : radiusSteps) {
                filtered = new ArrayList<>();
                for (PlaceResult place : places) {
                    if (haversine(centerLat, centerLng, place.lat, place.lng) <= radius) filtered.add(place);
                }
                usedRadius = radius;
                if (!filtered.isEmpty()) break;
            }

            if (filtered.isEmpty()) {
                final double cLat = centerLat;
                final double cLng = centerLng;
                List<PlaceResult> byDistance = new ArrayList<>(places);
                byDistance.sort((a, b) -> sign(haversine(cLat, cLng, a.lat, a.lng) - haversine(cLat, cLng, b.lat, b.lng)));
                PlaceResult nearest = byDistance.isEmpty() ? null : byDistance.get(0);
                if (nearest == null) {
                    log.warn("[{}] 반경 {}km 내 후보 없음 — 활동 제외", activity.slotId, usedRadius);
                    continue;
                }
                filtered = new ArrayList<>(List.of(nearest));
                log.warn("[{}] 반경 {}km 내 후보 없음 — 가장 가까운 후보로 대체: {}", activity.slotId, usedRadius, nearest.name);
            }

            if (usedRadius > 3) {
                log.warn("[{}] 반경 {}km로 확장하여 후보 검색", activity.slotId, usedRadius);
            }

            List<PlaceResult> typeSpecific = new ArrayList<>();
            for (PlaceResult place : filtered) {
                boolean keepIt;
                if ("food".equals(activity.type)) {
                    keepIt = !isCafeLike(place) || isFoodLike(place);
                } else if ("cafe".equals(activity.type)) {
                    keepIt = !isFoodLike(place) || isCafeLike(place);
                } else if (activity.subtype != null && !activity.subtype.isEmpty()) {
                    keepIt = matchesActivityPlace(place, activity.subtype);
                } else {
                    keepIt = true;
                }
                if (keepIt) typeSpecific.add(place);
            }
            if (!typeSpecific.isEmpty()) {
                filtered = typeSpecific;
            } else if (isStrictActivitySubtype(activity.subtype)) {
                addStrictHint(ctx, activity);
                log.warn("[{}] subtype={} strict match 실패 — 활동 제외", activity.slotId, activity.subtype);
                continue;
            }

            ScoreOptions options = new ScoreOptions(chainPenalty, compactRoute, ctx.diversityHistory);
            List<ScoredEntry> scored = new ArrayList<>();
            for (PlaceResult place : filtered) {
                double distance = haversine(centerLat, centerLng, place.lat, place.lng);
                double score = scoreCandidate(place, distance, intent.mode, preferences, options)
                        + getActivitySubtypeMatchBonus(place, activity.subtype)
                        + getActivityBrandBonus(place, activity.subtype);
                scored.add(new ScoredEntry(place, distance, score));
            }

            List<ScoredEntry> pool = buildCandidatePool(scored, ctx);
            PlaceResult picked = pool.isEmpty() ? null : pool.get(0).place();

            if (picked == null) {
                log.warn("[{}] 점수 계산 후 후보 없음 — 활동 제외", activity.slotId);
                continue;
            }

            List<PlaceResult> poolPlaces = new ArrayList<>();
            for (ScoredEntry entry : pool) poolPlaces.add(entry.place());
            ctx.candidates.put(activity.slotId, poolPlaces);

            double dist = haversine(centerLat, centerLng, picked.lat, picked.lng);
            double score = picked.score != null
                    ? picked.score
                    : scoreCandidate(picked, dist, intent.mode, preferences, options);
            log.info("[{}] 후보 {}개, 대표: {} ({}km, score {}, source={})",
                    activity.slotId, pool.size(), picked.name, JsText.toFixed(dist, 2),
                    JsText.toFixed(score, 2), picked.source != null ? picked.source : "mix");

            if (dynamicCenter) {
                currentCenterLat = picked.lat;
                currentCenterLng = picked.lng;
            }
        }
    }
}
