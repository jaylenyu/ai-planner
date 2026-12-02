package us.dateplanner.ai.step;

import static us.dateplanner.ai.step.ParseInputKeywords.ACTIVITY_KEYWORDS;
import static us.dateplanner.ai.step.ParseInputKeywords.MENU_PREFERENCE_KEYWORDS;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import us.dateplanner.ai.llm.OpenRouterClient;
import us.dateplanner.ai.model.ActivitySlot;
import us.dateplanner.ai.model.LocationCandidateLog;
import us.dateplanner.ai.model.ParsedInput;
import us.dateplanner.ai.model.PipelineContext;
import us.dateplanner.ai.model.RequestedCounts;
import us.dateplanner.ai.model.SoftConstraints;
import us.dateplanner.ai.util.ActivityRegistry;
import us.dateplanner.ai.util.LocationUtil;
import us.dateplanner.shared.region.RegionService;
import us.dateplanner.shared.util.JsText;

/**
 * parse-input.step.ts 포팅.
 * JS 정규식 차이: \s → JsText.JS_WS_CLASS, 문자열 끝 $ → \z (이 파일에서는 $ 를 쓰는 패턴 없음), \d 는 ASCII 동일.
 */
@Component
public class ParseInputStep {
    private static final Logger log = LoggerFactory.getLogger(ParseInputStep.class);

    private static final ObjectMapper MAPPER =
            new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL);

    /** JS \s 와 동일한 단일 문자 클래스 */
    private static final String WS = "[" + JsText.JS_WS_CLASS + "]";

    /** 정규식 리터럴 안의 \s 를 JS 의미의 공백 클래스로 치환해 컴파일 */
    private static Pattern re(String regex) {
        return Pattern.compile(regex.replace("\\s", WS));
    }

    private static final Pattern WS_RUN = Pattern.compile(WS + "+");

    private record FlowTokenDef(
            String keyword, String type, String slotQuery, String subtype, Integer anchorMinutes, String kind) {}

    private record FlowHit(FlowTokenDef def, int idx) {
        String keyword() {
            return def.keyword();
        }
    }

    private static final int FLOW_WINDOW_CHARS = 18;
    private static final List<String> DINNER_ALCOHOL_KEYWORDS = List.of(
            "이자카야", "술집", "와인바", "펍", "하이볼", "포차", "칵테일", "맥주", "수제맥주", "와인");
    private static final List<String> CAFE_FLOW_KEYWORDS =
            List.of("브런치카페", "카페", "커피", "디저트", "브런치 카페", "루프탑카페");
    private static final List<String> OUTDOOR_FLOW_KEYWORDS = List.of("산책", "공원", "한강", "바다", "해변", "야경");
    private static final Set<String> FOOD_SLOT_KEYWORDS = buildFoodSlotKeywords();
    private static final Pattern FOOD_HEAVY_TRIGGERS = re("맛집\\s*위주|먹는\\s*거\\s*위주|먹방|식사\\s*위주");
    private static final Pattern CAFE_HEAVY_TRIGGERS = re("카페\\s*위주|카페\\s*좋은\\s*데|카페\\s*투어|감성\\s*카페");
    private static final Pattern INDOOR_TRIGGERS = re("실내|비\\s*오는|비\\s*내리|우천");
    private static final Pattern END_BY_PATTERN =
            re("(?:(아침|오전|점심|오후|저녁|밤)\\s*)?(\\d{1,2})\\s*시\\s*(?:전|전에|까지)");
    private static final Pattern DURATION_CAP_PATTERN = re("(\\d{1,2})\\s*시간\\s*(?:안|내|이내)");
    private static final Pattern COUNT_PATTERN =
            re("(맛집|식당|음식점|카페|액티비티|놀거리)\\s*(\\d+)\\s*(?:곳|군데|개)");
    private static final Pattern COMPACT_ROUTE_TRIGGERS = re("동선\\s*최소|가까운\\s*동선|이동\\s*최소|동선\\s*효율|효율적");
    private static final Pattern ANCHOR_AREA_PATTERN = re("([가-힣A-Za-z0-9]{2,12})\\s*(?:근처|인근|주변|쪽)");

    private record UnsupportedPattern(Pattern pattern, String message) {}

    private static final List<UnsupportedPattern> UNSUPPORTED_PATTERNS = List.of(
            new UnsupportedPattern(re("예산|\\d+\\s*만원|저렴|가성비"), "예산 제약은 아직 지원되지 않습니다."),
            new UnsupportedPattern(re("사람\\s*(?:많|적|없)|혼잡|붐비"), "혼잡도/사람 수 조건은 아직 지원되지 않습니다."),
            new UnsupportedPattern(re("차\\s*없|대중교통|렌터카|도보"), "대중교통/렌터카 이동 조건은 아직 지원되지 않습니다."),
            new UnsupportedPattern(re("\\d+\\s*박\\s*\\d+\\s*일|첫날|둘째날|셋째날"), "다일차 일정은 아직 지원되지 않습니다."),
            new UnsupportedPattern(re("새벽|심야|밤새"), "새벽/심야 일정은 아직 지원되지 않습니다."));

    private record ThemeDef(String theme, Pattern pattern) {}

    private static final List<ThemeDef> THEME_DEFS = List.of(
            new ThemeDef("seaside", re("바다|해변|오션뷰")),
            new ThemeDef("nature", re("자연|풍경|숲|전망")),
            new ThemeDef("photo", re("사진\\s*찍|포토|인생샷|뷰\\s*좋")),
            new ThemeDef("nightView", re("야경|전망대")),
            new ThemeDef("shopping", re("쇼핑|백화점|쇼핑몰")));

    private record PresetDef(String preset, Pattern pattern) {}

    private static final List<PresetDef> STYLE_PRESET_DEFS = List.of(
            new PresetDef("romantic", re("기념일|분위기\\s*좋|감성|로맨틱")),
            new PresetDef("safeDate", re("첫\\s*데이트|무난한|어색하지\\s*않")),
            new PresetDef("healing", re("힐링|조용한|쉬고\\s*싶")),
            new PresetDef("active", re("액티비티|스트레스\\s*풀|활동적|놀고\\s*싶|놀건데|놀\\s*수\\s*있게")),
            new PresetDef("familyFriendly", re("부모님|가족")),
            new PresetDef("unique", re("뻔하지\\s*않|색다른|독특한")));

    private static final List<FlowTokenDef> FLOW_TOKEN_DEFS = buildFlowTokenDefs();

    private static Set<String> buildFoodSlotKeywords() {
        Set<String> set = new LinkedHashSet<>(List.of(
                "맛집", "한식", "일식", "중식", "양식", "고기", "해산물", "치킨", "파스타", "피자", "브런치", "점심", "저녁",
                "해장국", "국밥", "감자탕", "설렁탕", "삼겹살", "갈비", "초밥", "스시", "라멘", "햄버거", "버거", "스테이크",
                "돈카츠", "우동", "소바", "오마카세", "덮밥", "회", "쌀국수"));
        set.addAll(DINNER_ALCOHOL_KEYWORDS);
        return set;
    }

    private static List<FlowTokenDef> buildFlowTokenDefs() {
        List<FlowTokenDef> defs = new ArrayList<>();
        defs.add(new FlowTokenDef("브런치카페", "food", "브런치 카페", null, 660, null));
        defs.add(new FlowTokenDef("브런치 카페", "food", "브런치 카페", null, 660, null));
        defs.add(new FlowTokenDef("브런치", "food", "브런치 카페", null, 660, "meal"));
        defs.add(new FlowTokenDef("점심", "food", "점심 맛집", null, 720, "meal"));
        defs.add(new FlowTokenDef("저녁", "food", "저녁 맛집", null, 1080, "meal"));

        for (String keyword : FOOD_SLOT_KEYWORDS) {
            if (keyword.equals("점심") || keyword.equals("저녁") || keyword.equals("브런치")) continue;
            Integer anchorMinutes = DINNER_ALCOHOL_KEYWORDS.contains(keyword) ? 1080 : null;
            defs.add(new FlowTokenDef(keyword, "food", keyword, null, anchorMinutes, null));
        }

        for (String keyword : CAFE_FLOW_KEYWORDS) {
            String slotQuery = keyword.contains("브런치") || keyword.contains("카페")
                    ? JsText.trim(WS_RUN.matcher(keyword).replaceAll(" "))
                    : "카페";
            defs.add(new FlowTokenDef(keyword, "cafe", slotQuery, null, null, null));
        }

        for (String keyword : List.of("영화", "볼링", "쇼핑", "노래방", "방탈출", "클라이밍")) {
            defs.add(new FlowTokenDef(
                    keyword, "activity", keyword, ActivityRegistry.resolveActivitySubtype(keyword), null, null));
        }

        for (String keyword : List.of("전시", "박물관", "뮤지컬")) {
            defs.add(new FlowTokenDef(
                    keyword, "attraction", keyword, ActivityRegistry.resolveActivitySubtype(keyword), null, null));
        }

        for (String keyword : OUTDOOR_FLOW_KEYWORDS) {
            defs.add(new FlowTokenDef(
                    keyword, "rest", keyword, ActivityRegistry.resolveActivitySubtype(keyword), null, null));
        }

        return defs;
    }

    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]");
    private static final Pattern CODE_FENCE = Pattern.compile("```.*?```", Pattern.DOTALL);
    private static final Pattern ROLE_PREFIX = re("(?:system|assistant|user)\\s*:");
    private static final Pattern ROLE_PREFIX_CI =
            Pattern.compile(ROLE_PREFIX.pattern(), Pattern.CASE_INSENSITIVE);
    private static final Pattern JSON_BLOCK = Pattern.compile("\\{.*\\}", Pattern.DOTALL);
    private static final Pattern EVENING_RE = Pattern.compile("저녁|밤|야간");
    private static final Pattern MORNING_RE = Pattern.compile("아침|오전|브런치");
    private static final Pattern AFTERNOON_RE = Pattern.compile("점심|낮|오후");

    private static final List<String> VALID_TIME_OF_DAY = List.of("morning", "afternoon", "evening", "full-day");

    private static final String SYSTEM_PROMPT = """
            여행/데이트 요청을 JSON으로 변환. 반드시 아래 형식만 출력:
            {"location":"지역명","activities":["활동1","활동2"],"timeOfDay":"morning|afternoon|evening|full-day","preferences":[]}

            location: 입력에서 지역명을 최대한 그대로 추출. 연남동/상수동/합정→홍대, 익선동/삼청동→종로, 해방촌/경리단길→이태원, 성수/뚝섬/성수동→성수동(절대로 "성수"로 축약하지 말 것). 그 외 지역은 입력 그대로(부산, 양양, 상주, 남해, 청도군, 제주 등 지방 도시 포함). 지역명이 없으면 "서울".
            activities 2~4개 (목록에서만): 한식 일식 중식 양식 고기 해산물 치킨 브런치 맛집 저녁 점심 카페 디저트 영화 볼링 쇼핑 노래방 방탈출 클라이밍 전시 박물관 뮤지컬 산책 공원 한강
            매핑: 오마카세/초밥→일식, 삼겹살/갈비→고기, 치맥→치킨, 바/이자카야→저녁, 카페투어→카페, 야경→산책, 미술관/갤러리→전시
            timeOfDay: 아침/오전→morning, 점심/낮→afternoon, 저녁/밤→evening, 그외→full-day""";

    private final OpenRouterClient llm;
    private final RegionService regionService;

    public ParseInputStep(OpenRouterClient llm, RegionService regionService) {
        this.llm = llm;
        this.regionService = regionService;
        if (!llm.hasApiKey()) {
            log.error("OPENROUTER_API_KEY가 설정되지 않았습니다.");
        }
    }

    // ---- helpers (module-level functions in the original) ----

    private static String buildSlotId(int index) {
        return "slot-" + index;
    }

    private static String formatMinutes(int minutes) {
        int hour = Math.floorDiv(minutes, 60);
        int min = Math.floorMod(minutes, 60);
        return String.format("%02d:%02d", hour, min);
    }

    private static void addHint(List<String> target, String message) {
        if (!target.contains(message)) target.add(message);
    }

    private static Integer resolveClockMinutes(String hourRaw, String period) {
        int hour = Integer.parseInt(hourRaw);
        if (hour < 0 || hour > 23) return null;
        if ("아침".equals(period) || "오전".equals(period)) return hour * 60;
        if ("점심".equals(period)) return (hour == 12 ? 12 : hour + 12) * 60;
        if ("오후".equals(period) || "저녁".equals(period) || "밤".equals(period)) {
            int normalized = hour < 12 ? hour + 12 : hour;
            return normalized * 60;
        }
        return hour * 60;
    }

    private static List<FlowHit> findAllKeywordHits(String rawInput) {
        List<FlowHit> hits = new ArrayList<>();
        for (FlowTokenDef def : FLOW_TOKEN_DEFS) {
            int from = 0;
            while (from < rawInput.length()) {
                int idx = rawInput.indexOf(def.keyword(), from);
                if (idx < 0) break;
                hits.add(new FlowHit(def, idx));
                from = idx + def.keyword().length();
            }
        }

        // JS Array.prototype.sort 는 안정 정렬 — List.sort 도 안정
        hits.sort(Comparator.<FlowHit>comparingInt(FlowHit::idx)
                .thenComparing(Comparator.comparingInt((FlowHit h) -> h.keyword().length()).reversed()));

        List<FlowHit> filtered = new ArrayList<>();
        for (FlowHit hit : hits) {
            boolean overlapped = false;
            for (FlowHit prev : filtered) {
                if (hit.idx() >= prev.idx() && hit.idx() < prev.idx() + prev.keyword().length()) {
                    overlapped = true;
                    break;
                }
            }
            if (!overlapped) filtered.add(hit);
        }
        return filtered;
    }

    private static final List<String> GENERIC_NEARBY = List.of("맛집", "점심 맛집", "저녁 맛집", "브런치 카페");
    private static final List<String> GENERIC_FOOD = List.of("맛집", "점심 맛집", "저녁 맛집");

    /** @return 없으면 null */
    private static Integer selectNearbyFoodHit(List<FlowHit> hits, int currentIdx) {
        FlowHit current = hits.get(currentIdx);
        List<Integer> candidates = new ArrayList<>();
        for (int idx = 0; idx < hits.size(); idx++) {
            if (idx <= currentIdx) continue;
            FlowHit hit = hits.get(idx);
            if (!"food".equals(hit.def().type()) || "meal".equals(hit.def().kind())) continue;
            if (hit.idx() - current.idx() <= FLOW_WINDOW_CHARS) candidates.add(idx);
        }

        if (candidates.isEmpty()) return null;
        for (int idx : candidates) {
            if (!GENERIC_NEARBY.contains(hits.get(idx).def().slotQuery())) return idx;
        }
        return candidates.get(0);
    }

    private static final class SourcedSlot {
        final ActivitySlot slot;
        final int sourceIndex;

        SourcedSlot(ActivitySlot slot, int sourceIndex) {
            this.slot = slot;
            this.sourceIndex = sourceIndex;
        }
    }

    private static void pushSlot(List<SourcedSlot> slots, SourcedSlot slot) {
        if (slots.isEmpty()) {
            slots.add(slot);
            return;
        }
        SourcedSlot prev = slots.get(slots.size() - 1);

        boolean close = slot.sourceIndex - prev.sourceIndex <= FLOW_WINDOW_CHARS;
        boolean sameType = Objects.equals(prev.slot.type, slot.slot.type);
        boolean sameAnchor = Objects.equals(prev.slot.anchorMinutes, slot.slot.anchorMinutes);
        boolean sameQuery = Objects.equals(prev.slot.slotQuery, slot.slot.slotQuery);
        boolean genericFood = GENERIC_FOOD.contains(slot.slot.slotQuery);

        if (close && sameType && sameAnchor && (sameQuery || genericFood)) {
            return;
        }

        if (close
                && sameType
                && sameAnchor
                && "food".equals(prev.slot.type)
                && GENERIC_FOOD.contains(prev.slot.slotQuery)
                && !Objects.equals(prev.slot.slotQuery, slot.slot.slotQuery)) {
            slots.set(slots.size() - 1, slot);
            return;
        }

        slots.add(slot);
    }

    private static ActivitySlot newSlot(
            String slotId, String keyword, String type, String slotQuery, String subtype, Integer anchorMinutes) {
        ActivitySlot s = new ActivitySlot();
        s.slotId = slotId;
        s.keyword = keyword;
        s.type = type;
        s.slotQuery = slotQuery;
        s.subtype = subtype;
        s.anchorMinutes = anchorMinutes;
        s.orderLocked = true;
        s.required = true;
        return s;
    }

    /** @return 슬롯이 2개 미만이면 null */
    static List<ActivitySlot> scanFlow(String rawInput) {
        List<FlowHit> hits = findAllKeywordHits(rawInput);
        if (hits.size() < 2) return null;

        Set<Integer> consumed = new HashSet<>();
        List<SourcedSlot> slots = new ArrayList<>();

        for (int i = 0; i < hits.size(); i++) {
            if (consumed.contains(i)) continue;
            FlowHit hit = hits.get(i);

            if ("meal".equals(hit.def().kind())) {
                Integer nearbyFoodIdx = selectNearbyFoodHit(hits, i);
                FlowHit paired = nearbyFoodIdx != null ? hits.get(nearbyFoodIdx) : null;
                if (nearbyFoodIdx != null) consumed.add(nearbyFoodIdx);

                String pairedSubtype = paired != null ? paired.def().subtype() : null;
                pushSlot(slots, new SourcedSlot(
                        newSlot(
                                buildSlotId(slots.size()),
                                paired != null ? paired.keyword() : hit.keyword(),
                                "food",
                                paired != null ? paired.def().slotQuery() : hit.def().slotQuery(),
                                pairedSubtype != null ? pairedSubtype : hit.def().subtype(),
                                hit.def().anchorMinutes()),
                        hit.idx()));
                continue;
            }

            pushSlot(slots, new SourcedSlot(
                    newSlot(
                            buildSlotId(slots.size()),
                            hit.keyword(),
                            hit.def().type(),
                            hit.def().slotQuery(),
                            hit.def().subtype(),
                            hit.def().anchorMinutes()),
                    hit.idx()));
        }

        List<ActivitySlot> normalized = new ArrayList<>();
        for (SourcedSlot s : slots) normalized.add(s.slot);
        if (normalized.size() < 2) return null;

        boolean hasDinnerFood = normalized.stream()
                .anyMatch(slot -> "food".equals(slot.type) && Integer.valueOf(1080).equals(slot.anchorMinutes));
        if (hasDinnerFood) {
            ActivitySlot firstFood = normalized.stream()
                    .filter(slot -> "food".equals(slot.type) && slot.anchorMinutes == null)
                    .findFirst()
                    .orElse(null);
            if (firstFood != null) firstFood.anchorMinutes = 720;
        }

        return normalized.size() >= 2 ? normalized : null;
    }

    private static List<String> scanThemes(String rawInput) {
        List<String> out = new ArrayList<>();
        for (ThemeDef d : THEME_DEFS) if (d.pattern().matcher(rawInput).find()) out.add(d.theme());
        return out;
    }

    private static List<String> scanStylePresets(String rawInput) {
        List<String> out = new ArrayList<>();
        for (PresetDef d : STYLE_PRESET_DEFS) if (d.pattern().matcher(rawInput).find()) out.add(d.preset());
        return out;
    }

    /** @return 없으면 null */
    private static RequestedCounts scanRequestedCounts(String rawInput) {
        RequestedCounts counts = new RequestedCounts();
        Matcher m = COUNT_PATTERN.matcher(rawInput);
        while (m.find()) {
            String label = m.group(1);
            double countD = Double.parseDouble(m.group(2));
            if (!(countD > 0)) continue;
            int count = countD >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) countD;
            if (label.equals("카페")) counts.set("cafe", count);
            else if (label.equals("액티비티") || label.equals("놀거리")) counts.set("activity", count);
            else counts.set("food", count);
        }
        return counts.isEmpty() ? null : counts;
    }

    /** @return 없으면 null */
    private static SoftConstraints scanSoftConstraints(String rawInput) {
        SoftConstraints constraints = new SoftConstraints();
        boolean any = false;

        if (INDOOR_TRIGGERS.matcher(rawInput).find()) {
            constraints.indoorOnly = true;
            any = true;
        }
        if (COMPACT_ROUTE_TRIGGERS.matcher(rawInput).find()) {
            constraints.compactRoute = true;
            any = true;
        }

        Matcher endBy = END_BY_PATTERN.matcher(rawInput);
        if (endBy.find()) {
            Integer minutes = resolveClockMinutes(endBy.group(2), endBy.group(1));
            if (minutes != null) {
                constraints.endByMinutes = minutes;
                any = true;
            }
        }

        Matcher duration = DURATION_CAP_PATTERN.matcher(rawInput);
        if (duration.find()) {
            int hours = Integer.parseInt(duration.group(1));
            if (hours > 0) {
                constraints.durationCapMinutes = hours * 60;
                any = true;
            }
        }

        Matcher anchor = ANCHOR_AREA_PATTERN.matcher(rawInput);
        if (anchor.find() && !anchor.group(1).isEmpty()) {
            constraints.anchorArea = JsText.trim(anchor.group(1));
            any = true;
        }

        return any ? constraints : null;
    }

    private record Filler(String fillerStrategy, boolean chainPenalty) {}

    private static Filler resolveFillerStrategy(String rawInput, List<String> presets) {
        if (FOOD_HEAVY_TRIGGERS.matcher(rawInput).find()) return new Filler("food-heavy", false);
        if (CAFE_HEAVY_TRIGGERS.matcher(rawInput).find()) return new Filler("cafe-heavy", false);

        String fillerStrategy = "default";
        boolean chainPenalty = false;

        for (String preset : presets) {
            if (preset.equals("romantic") || preset.equals("safeDate")) fillerStrategy = "cafe-heavy";
            if (preset.equals("healing") || preset.equals("familyFriendly")) fillerStrategy = "calm";
            if (preset.equals("active")) fillerStrategy = "active";
            if (preset.equals("unique")) chainPenalty = true;
            if (preset.equals("safeDate") || preset.equals("familyFriendly")) chainPenalty = false;
        }

        return new Filler(fillerStrategy, chainPenalty);
    }

    /** 사용자 입력에서 활동 키워드를 직접 스캔 (GPT 폴백용) */
    static List<String> extractActivitiesFallback(String input, String mode) {
        List<String> found = new ArrayList<>();
        for (String k : ACTIVITY_KEYWORDS) if (input.contains(k)) found.add(k);
        if (found.size() >= 2) return new ArrayList<>(found.subList(0, Math.min(4, found.size())));
        return "date".equals(mode) ? new ArrayList<>(List.of("맛집", "카페")) : new ArrayList<>(List.of("맛집", "산책"));
    }

    static List<String> extractPreferencesFallback(String input) {
        List<String> found = new ArrayList<>();
        for (String k : MENU_PREFERENCE_KEYWORDS) if (input.contains(k)) found.add(k);
        return new ArrayList<>(found.subList(0, Math.min(3, found.size())));
    }

    // ---- step ----

    private String sanitizeInput(String raw) {
        String s = CONTROL_CHARS.matcher(raw).replaceAll("");
        s = CODE_FENCE.matcher(s).replaceAll("");
        Matcher m = ROLE_PREFIX_CI.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String match = m.group();
            m.appendReplacement(sb, Matcher.quoteReplacement(match.charAt(0) + "​" + match.substring(1)));
        }
        m.appendTail(sb);
        return JsText.trim(sb.toString());
    }

    public void execute(PipelineContext ctx) {
        ctx.rawInput = sanitizeInput(ctx.rawInput);

        if (!llm.hasApiKey()) {
            // 원본은 생성자에서 throw (부팅 실패). 여기서는 컨텍스트 로딩을 깨지 않도록 첫 호출 시점에 실패시킨다.
            throw new IllegalStateException("OPENROUTER_API_KEY가 설정되지 않았습니다.");
        }

        ParsedInput parsed = null;
        String gptLocation = null;

        try {
            OpenRouterClient.ChatCompletion response = llm.chat(SYSTEM_PROMPT, ctx.rawInput);

            if (response.usage() != null) {
                ctx.llmCost = (response.usage().promptTokens() * 0.15 + response.usage().completionTokens() * 0.6)
                        / 1_000_000;
            }

            String content = response.content();

            if (content == null || content.isEmpty()) {
                log.warn("빈 응답 (finish_reason={}) — 폴백 사용", response.finishReason());
            } else {
                Matcher jsonMatch = JSON_BLOCK.matcher(content);
                if (!jsonMatch.find()) {
                    log.warn("JSON 블록 없음 (원본: {}) — 폴백 사용", content.substring(0, Math.min(80, content.length())));
                } else {
                    JsonNode raw = MAPPER.readTree(jsonMatch.group());
                    ParsedInput candidate = validateLlmOutput(raw);
                    if (candidate != null) {
                        parsed = candidate;
                        gptLocation = candidate.location;
                    } else {
                        String dump = raw.toString();
                        log.warn("LLM 응답 검증 실패 (원본: {}) — 폴백 사용", dump.substring(0, Math.min(120, dump.length())));
                    }
                }
            }
        } catch (Exception err) {
            log.warn("GPT 호출 실패: {} — 폴백 사용", err.getMessage());
        }

        if (parsed == null) {
            List<String> activities = extractActivitiesFallback(ctx.rawInput, ctx.mode);
            String timeOfDay = EVENING_RE.matcher(ctx.rawInput).find()
                    ? "evening"
                    : MORNING_RE.matcher(ctx.rawInput).find()
                            ? "morning"
                            : AFTERNOON_RE.matcher(ctx.rawInput).find() ? "afternoon" : "full-day";
            List<String> preferences = extractPreferencesFallback(ctx.rawInput);

            parsed = new ParsedInput();
            parsed.location = "";
            parsed.activities = activities;
            parsed.timeOfDay = timeOfDay;
            parsed.preferences = preferences;
            log.warn("폴백 파싱 결과: {}", toJson(parsed));
        }

        Set<String> prefs = new LinkedHashSet<>(parsed.preferences);
        prefs.addAll(extractPreferencesFallback(ctx.rawInput));
        parsed.preferences = new ArrayList<>(new ArrayList<>(prefs).subList(0, Math.min(3, prefs.size())));

        List<String> unsupportedHints = new ArrayList<>();
        for (UnsupportedPattern p : UNSUPPORTED_PATTERNS) {
            if (p.pattern().matcher(ctx.rawInput).find()) addHint(unsupportedHints, p.message());
        }

        SoftConstraints softConstraints = scanSoftConstraints(ctx.rawInput);
        if (softConstraints != null && softConstraints.anchorArea != null && !softConstraints.anchorArea.isEmpty()) {
            String resolvedAnchorArea = regionService.resolveBest(softConstraints.anchorArea);
            if (resolvedAnchorArea != null && !resolvedAnchorArea.isEmpty()) {
                softConstraints.anchorArea = resolvedAnchorArea;
            } else {
                softConstraints.anchorArea = null;
            }
        }
        RequestedCounts requestedCounts = scanRequestedCounts(ctx.rawInput);
        List<String> themes = scanThemes(ctx.rawInput);
        List<String> stylePresets = scanStylePresets(ctx.rawInput);
        Filler filler = resolveFillerStrategy(ctx.rawInput, stylePresets);

        List<ActivitySlot> flow = scanFlow(ctx.rawInput);
        if (flow != null) {
            parsed.flow = flow;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < flow.size(); i++) {
                ActivitySlot s = flow.get(i);
                if (i > 0) sb.append(" → ");
                sb.append(s.slotId).append('(').append(s.slotQuery);
                if (s.anchorMinutes != null) sb.append('@').append(formatMinutes(s.anchorMinutes));
                sb.append(')');
            }
            log.info("흐름 감지: {}", sb);
        }

        parsed.themes = themes.isEmpty() ? null : themes;
        parsed.stylePresets = stylePresets.isEmpty() ? null : stylePresets;
        parsed.softConstraints = softConstraints;
        parsed.requestedCounts = requestedCounts;
        parsed.fillerStrategy = filler.fillerStrategy();
        parsed.chainPenalty = filler.chainPenalty();
        parsed.unsupportedHints = unsupportedHints.isEmpty() ? null : unsupportedHints;

        parsed.location = resolveLocation(ctx, gptLocation);
        ctx.parsed = parsed;
        ctx.unsupportedHints = new ArrayList<>(parsed.unsupportedHints != null ? parsed.unsupportedHints : List.of());
        log.info("파싱 완료: {}", toJson(parsed));
    }

    private static String toJson(Object o) {
        try {
            return MAPPER.writeValueAsString(o);
        } catch (Exception e) {
            return String.valueOf(o);
        }
    }

    /** @return 검증 실패 시 null */
    private ParsedInput validateLlmOutput(JsonNode obj) {
        if (obj == null || !obj.isObject()) return null;

        String location = obj.path("location").isTextual() ? JsText.trim(obj.get("location").asText()) : "";
        if (location.isEmpty() || location.length() > 30) return null;

        JsonNode tod = obj.get("timeOfDay");
        String timeOfDay = tod != null && tod.isTextual() && VALID_TIME_OF_DAY.contains(tod.asText())
                ? tod.asText()
                : "full-day";

        JsonNode acts = obj.get("activities");
        if (acts == null || !acts.isArray()) return null;
        List<String> activities = trimmedStrings(acts, 6);
        if (activities.isEmpty()) return null;

        JsonNode prefsNode = obj.get("preferences");
        List<String> preferences =
                prefsNode != null && prefsNode.isArray() ? trimmedStrings(prefsNode, 5) : new ArrayList<>();

        ParsedInput p = new ParsedInput();
        p.location = location;
        p.activities = activities;
        p.timeOfDay = timeOfDay;
        p.preferences = preferences;
        return p;
    }

    /** filter(string && trim().length>0).map(trim).slice(0, max) */
    private static List<String> trimmedStrings(JsonNode array, int max) {
        List<String> out = new ArrayList<>();
        for (JsonNode n : array) {
            if (!n.isTextual()) continue;
            String t = JsText.trim(n.asText());
            if (!t.isEmpty()) out.add(t);
        }
        return out.size() > max ? new ArrayList<>(out.subList(0, max)) : out;
    }

    /**
     * location 해석 우선순위:
     * 1. Deterministic trie scan (regionService.resolveBest) — 95%+ 케이스
     * 2. GPT location 검증 (rawInput 포함 여부 + resolveBest 재정규화)
     * 3. 서울 fallback
     */
    private String resolveLocation(PipelineContext ctx, String gptLocation) {
        // Step 1: 결정적 스캔 — registry 기반 최장 매칭
        String best = regionService.resolveBest(ctx.rawInput);
        if (best != null && !best.isEmpty()) {
            ctx.locationCandidates = List.of(new LocationCandidateLog(best, "trie", 1.0, best));
            return best;
        }

        // Step 2: GPT location 검증
        if (gptLocation != null && !gptLocation.isEmpty()) {
            String stripped = LocationUtil.stripLocationParticles(gptLocation);
            if (stripped.isEmpty()) stripped = gptLocation;
            boolean appearsInInput = ctx.rawInput.contains(gptLocation) || ctx.rawInput.contains(stripped);

            if (appearsInInput) {
                // GPT 출력을 registry로 재정규화 (환각 차단)
                String normalized = regionService.resolveBest(gptLocation);
                if (normalized != null && !normalized.isEmpty()) {
                    ctx.locationCandidates = List.of(new LocationCandidateLog(normalized, "gpt:validated", 0.9, normalized));
                    return normalized;
                }
                // Registry miss: alias-learning 파이프라인에 토큰 전달
                ctx.unrecognizedLocationToken = stripped;
                ctx.locationCandidates = List.of(new LocationCandidateLog(stripped, "gpt:unrecognized", 0.5, stripped));
                return stripped;
            }

            log.warn("GPT location \"{}\" 이 rawInput에 없어 무시", gptLocation);
        }

        // Step 3: 서울 fallback
        ctx.locationCandidates = List.of(new LocationCandidateLog("서울", "fallback", 0.3, "서울"));
        return "서울";
    }
}
