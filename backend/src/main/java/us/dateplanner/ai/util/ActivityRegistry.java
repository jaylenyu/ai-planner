package us.dateplanner.ai.util;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import us.dateplanner.ai.model.PlaceResult;
import us.dateplanner.shared.util.JsText;

/** activity-registry.ts 포팅. subtype 은 문자열 키(movie, bowling, ...)를 그대로 사용한다. */
public final class ActivityRegistry {
    private ActivityRegistry() {}

    public record ActivityDefinition(
            String subtype,
            String type,
            String label,
            List<String> synonyms,
            List<String> searchQueries,
            String fallbackQuery,
            List<String> allowKeywords,
            List<String> rejectKeywords,
            List<String> preferredBrands,
            boolean strictMatching) {}

    /** Object.values 순회 순서 = 삽입 순서이므로 LinkedHashMap. */
    private static final Map<String, ActivityDefinition> ACTIVITY_DEFINITIONS = new LinkedHashMap<>();

    private static void put(
            String subtype,
            String type,
            String label,
            List<String> synonyms,
            List<String> searchQueries,
            String fallbackQuery,
            List<String> allowKeywords,
            List<String> rejectKeywords,
            List<String> preferredBrands) {
        ACTIVITY_DEFINITIONS.put(
                subtype,
                new ActivityDefinition(
                        subtype, type, label, synonyms, searchQueries, fallbackQuery, allowKeywords,
                        rejectKeywords, preferredBrands, true));
    }

    static {
        put("movie", "activity", "영화",
                List.of("영화", "영화관", "시네마", "cgv", "메가박스", "롯데시네마"),
                List.of("영화관", "CGV", "메가박스", "롯데시네마", "시네마", "독립영화관"),
                "영화관",
                List.of("영화관", "영화", "시네마", "cgv", "메가박스", "롯데시네마"),
                List.of("복싱", "헬스", "스튜디오", "오락실", "당구", "볼링", "카페", "노래방", "클라이밍", "방탈출"),
                List.of("cgv", "메가박스", "롯데시네마"));
        put("bowling", "activity", "볼링",
                List.of("볼링", "볼링장"),
                List.of("볼링장", "락볼링장", "볼링센터"),
                "볼링장",
                List.of("볼링", "볼링장", "락볼링", "볼링센터"),
                List.of("당구", "스크린골프", "오락실", "카페", "노래방"),
                null);
        put("karaoke", "activity", "노래방",
                List.of("노래방", "코인노래방", "가라오케"),
                List.of("노래방", "코인노래방", "가라오케"),
                "노래방",
                List.of("노래방", "코인노래방", "가라오케"),
                List.of("볼링", "오락실", "카페", "클럽"),
                null);
        put("escapeRoom", "activity", "방탈출",
                List.of("방탈출", "방탈출카페"),
                List.of("방탈출", "방탈출카페", "escape room"),
                "방탈출",
                List.of("방탈출", "탈출카페", "escape"),
                List.of("보드게임", "오락실", "카페"),
                null);
        put("climbing", "activity", "클라이밍",
                List.of("클라이밍", "볼더링", "클라이밍센터", "클라이밍짐"),
                List.of("클라이밍센터", "볼더링", "클라이밍짐"),
                "클라이밍센터",
                List.of("클라이밍", "볼더링", "클라이밍센터", "클라이밍짐"),
                List.of("헬스", "필라테스", "복싱", "요가"),
                null);
        put("shopping", "activity", "쇼핑",
                List.of("쇼핑", "쇼핑몰", "백화점", "아울렛"),
                List.of("쇼핑몰", "백화점", "아울렛", "복합쇼핑몰"),
                "쇼핑몰",
                List.of("쇼핑몰", "백화점", "아울렛", "복합쇼핑몰", "mall"),
                List.of("마트", "편의점", "카페", "볼링"),
                null);
        put("exhibition", "attraction", "전시",
                List.of("전시", "전시회", "갤러리", "미술관"),
                List.of("전시관", "갤러리", "미술관", "전시회"),
                "전시관",
                List.of("전시", "전시관", "갤러리", "미술관"),
                List.of("카페", "스튜디오", "공방", "사진관"),
                null);
        put("museum", "attraction", "박물관",
                List.of("박물관", "뮤지엄"),
                List.of("박물관", "뮤지엄"),
                "박물관",
                List.of("박물관", "뮤지엄"),
                List.of("미술관", "카페", "기념품"),
                null);
        put("musical", "attraction", "뮤지컬",
                List.of("뮤지컬", "공연", "연극"),
                List.of("뮤지컬 공연장", "공연장", "연극"),
                "공연장",
                List.of("뮤지컬", "공연장", "공연", "연극"),
                List.of("노래방", "영화관", "클럽"),
                null);
        put("walk", "rest", "산책",
                List.of("산책", "산책로"),
                List.of("산책로", "공원 산책", "걷기 좋은 길"),
                "산책로",
                List.of("산책", "산책로", "공원", "둘레길", "걷기", "길"),
                List.of("카페", "식당", "헬스"),
                null);
        put("park", "rest", "공원",
                List.of("공원"),
                List.of("공원", "도시공원"),
                "공원",
                List.of("공원", "생태공원", "도시공원"),
                List.of("카페", "식당", "주차장"),
                null);
        put("riverfront", "rest", "한강",
                List.of("한강", "강변"),
                List.of("한강공원", "강변 산책", "강변 공원"),
                "한강공원",
                List.of("한강", "강변", "한강공원", "시민공원"),
                List.of("카페", "식당"),
                null);
        put("seaside", "rest", "바다",
                List.of("바다", "해변", "오션뷰"),
                List.of("해변", "바다", "해수욕장", "오션뷰"),
                "해변",
                List.of("바다", "해변", "해수욕장", "오션뷰", "해안"),
                List.of("카페", "식당"),
                null);
        put("nightView", "rest", "야경",
                List.of("야경", "전망대"),
                List.of("야경", "전망대", "야경 명소"),
                "전망대",
                List.of("야경", "전망대", "스카이", "타워", "루프탑"),
                List.of("카페", "식당"),
                null);
    }

    private static String normalize(String value) {
        return JsText.squashLower(value);
    }

    /** @return 없으면 null */
    public static ActivityDefinition getActivityDefinition(String subtype) {
        if (subtype == null || subtype.isEmpty()) return null;
        return ACTIVITY_DEFINITIONS.get(subtype);
    }

    /** @return 없으면 null */
    public static String resolveActivitySubtype(String raw) {
        String normalized = normalize(raw);
        for (ActivityDefinition def : ACTIVITY_DEFINITIONS.values()) {
            for (String keyword : def.synonyms()) {
                if (normalized.contains(normalize(keyword))) return def.subtype();
            }
        }
        return null;
    }

    public static List<String> buildActivityQueries(String location, String subtype, String fallbackBase) {
        ActivityDefinition def = ACTIVITY_DEFINITIONS.get(subtype);
        String base = fallbackBase == null ? null : JsText.trim(fallbackBase);
        List<String> queries = new java.util.ArrayList<>();
        for (String query : def.searchQueries()) {
            queries.add(JsText.trim(location + " " + query));
        }
        if (base != null && !base.isEmpty()) queries.add(0, base);
        return List.copyOf(new LinkedHashSet<>(queries));
    }

    public static int getActivitySearchDisplay(String subtype) {
        if (subtype == null || subtype.isEmpty()) return 5;
        return 8;
    }

    public static boolean isStrictActivitySubtype(String subtype) {
        ActivityDefinition def = getActivityDefinition(subtype);
        return def != null && def.strictMatching();
    }

    public static boolean matchesActivityPlace(PlaceResult place, String subtype) {
        ActivityDefinition def = getActivityDefinition(subtype);
        if (def == null) return true;
        String text = normalize(place.name + " " + place.category + " " + place.address);
        for (String keyword : def.rejectKeywords()) {
            if (text.contains(normalize(keyword))) return false;
        }
        for (String keyword : def.allowKeywords()) {
            if (text.contains(normalize(keyword))) return true;
        }
        return false;
    }

    public static double getActivityBrandBonus(PlaceResult place, String subtype) {
        ActivityDefinition def = getActivityDefinition(subtype);
        if (def == null || def.preferredBrands() == null || def.preferredBrands().isEmpty()) return 0;
        String text = normalize(place.name + " " + place.category);
        for (String brand : def.preferredBrands()) {
            if (text.contains(normalize(brand))) return 0.35;
        }
        return 0;
    }

    public static double getActivitySubtypeMatchBonus(PlaceResult place, String subtype) {
        if (subtype == null || subtype.isEmpty()) return 0;
        return matchesActivityPlace(place, subtype) ? 0.5 : -0.4;
    }

    /** 테스트/디버깅용 읽기 전용 뷰 */
    public static Map<String, ActivityDefinition> definitions() {
        return Collections.unmodifiableMap(ACTIVITY_DEFINITIONS);
    }
}
