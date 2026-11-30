package us.dateplanner.ai.util;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import us.dateplanner.shared.util.JsText;

/** location.util.ts 포팅. */
public final class LocationUtil {
    private LocationUtil() {}

    /**
     * TRAILING_PARTICLE_REGEX — 날 텍스트에서 지명 뒤 조사를 제거. stripLocationParticles() 전용.
     * (도/라도/은/는/이/가/나/와/과/랑/하고 는 지명 끝과 겹쳐 의도적으로 제외 — 원본 주석 참조)
     * JS 의 $ 는 문자열 끝 → Java \z.
     */
    private static final Pattern TRAILING_PARTICLE_REGEX = Pattern.compile(
            "(?:에서|으로|로|부터|까지|이라도|이나|마저|조차|밖에|께서|께|쯤|정도|근처|주변|부근|일대|쪽|만|씩|뿐|요|에)\\z");

    private static final Pattern TRAILING_PUNCT_REGEX =
            Pattern.compile("[.,!?" + JsText.JS_WS_CLASS + "]+\\z");

    private static final Pattern QUOTES = Pattern.compile("[\"']");

    public static final Set<String> LOCATION_STOP_WORDS = Collections.unmodifiableSet(new LinkedHashSet<>(List.of(
            "여행", "일정", "데이트", "코스", "추천", "음식", "먹을", "해줘", "뭐해", "뭐하지", "뭐할", "가자", "갈래",
            "해보자", "봅시다", "살펴봐", "추천해", "점심", "저녁", "브런치", "맛집", "카페", "영화", "볼링", "쇼핑",
            "노래방", "방탈출", "클라이밍", "전시", "박물관", "뮤지컬", "산책", "공원", "한강", "당일치기")));

    /** 날 텍스트에서 지명 뒤 조사·구두점을 반복 제거한다. */
    public static String stripLocationParticles(String loc) {
        if (loc == null || loc.isEmpty()) return "";
        String normalized = JsText.trim(QUOTES.matcher(loc).replaceAll(""));
        String prev = "";
        while (!prev.equals(normalized) && !normalized.isEmpty()) {
            prev = normalized;
            normalized = TRAILING_PARTICLE_REGEX.matcher(normalized).replaceFirst("");
            normalized = TRAILING_PUNCT_REGEX.matcher(normalized).replaceFirst("");
        }
        return JsText.trim(normalized);
    }

    /** 이미 파싱된 지명 정규화: 따옴표·공백 제거만 수행 (조사 제거 없음). */
    public static String normalizeLocation(String loc) {
        if (loc == null || loc.isEmpty()) return "서울";
        String normalized = JsText.trim(QUOTES.matcher(loc).replaceAll(""));
        return normalized.isEmpty() ? "서울" : normalized;
    }
}
