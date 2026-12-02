package us.dateplanner.ai.step;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import us.dateplanner.ai.llm.OpenRouterClient;
import us.dateplanner.ai.llm.OpenRouterClient.ChatCompletion;
import us.dateplanner.ai.model.ActivitySlot;
import us.dateplanner.ai.model.ParsedInput;
import us.dateplanner.ai.model.PipelineContext;
import us.dateplanner.shared.region.RegionService;

/** parse-input.step.spec.ts 포팅 (13개). */
class ParseInputStepTest {
    private OpenRouterClient llm;
    private RegionService regionService;
    private ParseInputStep step;

    @BeforeEach
    void setUp() {
        llm = mock(OpenRouterClient.class);
        when(llm.hasApiKey()).thenReturn(true);
        regionService = mock(RegionService.class);
        Map<String, String> table = new LinkedHashMap<>();
        for (String k : List.of("강남", "부산", "해운대", "성수동", "이태원", "제주", "연남동")) table.put(k, k);
        when(regionService.resolveBest(anyString())).thenAnswer(inv -> {
            String text = inv.getArgument(0);
            for (Map.Entry<String, String> e : table.entrySet()) {
                if (text.contains(e.getKey())) return e.getValue();
            }
            return null;
        });
        step = new ParseInputStep(llm, regionService);
    }

    private static PipelineContext ctx(String raw) {
        return new PipelineContext(raw, "date");
    }

    private static ChatCompletion gptOk(String location, String... activities) {
        String acts = activities.length == 0
                ? "[\"맛집\",\"카페\"]"
                : "[" + String.join(",", java.util.Arrays.stream(activities).map(a -> "\"" + a + "\"").toList()) + "]";
        return new ChatCompletion(
                "{\"location\":\"" + location + "\",\"activities\":" + acts
                        + ",\"timeOfDay\":\"full-day\",\"preferences\":[]}",
                "stop",
                null);
    }

    private void stubOk(ChatCompletion c) {
        when(llm.chat(anyString(), anyString())).thenReturn(c);
    }

    private void stubFail() {
        when(llm.chat(anyString(), anyString())).thenThrow(new RuntimeException("API 오류"));
    }

    private void trieMiss() {
        when(regionService.resolveBest(anyString())).thenReturn(null);
    }

    @Test
    void rawInput에_지역이_있으면_trie_scan이_우선한다() {
        stubOk(gptOk("진주"));
        PipelineContext c = ctx("강남에서 저녁 먹고 싶어");
        step.execute(c);
        assertEquals("강남", c.parsed.location);
        assertEquals("trie", c.locationCandidates.get(0).source());
    }

    @Test
    void trie_miss_시_GPT_location이_rawInput에_있으면_unrecognized로_채택한다() {
        stubOk(gptOk("용리단길"));
        trieMiss();
        PipelineContext c = ctx("용리단길 맛집 추천해줘");
        step.execute(c);
        assertEquals("용리단길", c.parsed.location);
        assertEquals("용리단길", c.unrecognizedLocationToken);
    }

    @Test
    void GPT_location이_rawInput에_없으면_환각으로_버리고_fallback() {
        stubOk(gptOk("진주"));
        trieMiss();
        PipelineContext c = ctx("강남에서 맛집 추천");
        step.execute(c);
        assertEquals("서울", c.parsed.location);
        assertEquals("fallback", c.locationCandidates.get(0).source());
    }

    @Test
    void GPT_호출_실패_시_trie_scan으로_location을_추출한다() {
        stubFail();
        PipelineContext c = ctx("해운대 맛집 여행");
        step.execute(c);
        assertEquals("해운대", c.parsed.location);
        assertEquals("trie", c.locationCandidates.get(0).source());
    }

    @Test
    void GPT_빈_응답_시_trie_scan으로_location을_추출한다() {
        stubOk(new ChatCompletion("", "stop", null));
        PipelineContext c = ctx("이태원에서 저녁 먹고 싶어");
        step.execute(c);
        assertEquals("이태원", c.parsed.location);
    }

    @Test
    void trie_miss_GPT_실패_시_서울로_fallback() {
        stubFail();
        trieMiss();
        PipelineContext c = ctx("당일치기 여행 추천해줘");
        step.execute(c);
        assertEquals("서울", c.parsed.location);
        assertEquals("fallback", c.locationCandidates.get(0).source());
    }

    @Test
    void locationCandidates는_항상_1개_이상_채워진다() {
        stubOk(gptOk("제주"));
        PipelineContext c = ctx("제주도 여행 일정");
        step.execute(c);
        assertNotNull(c.locationCandidates);
        assertTrue(c.locationCandidates.size() > 0);
    }

    @Test
    void GPT가_빈_location을_반환하면_trie_scan이_동작한다() {
        stubOk(gptOk(""));
        PipelineContext c = ctx("부산 해운대 여행");
        step.execute(c);
        assertTrue(List.of("부산", "해운대").contains(c.parsed.location));
    }

    @Test
    void 원문에_시간_흐름이_있으면_flow_슬롯이_순서대로_채워진다() {
        stubOk(gptOk("부천", "맛집", "카페", "저녁", "산책"));
        PipelineContext c = ctx("오늘 부천에서 맛집갔다가 이쁜 카페가고싶어. 저녁은 이자카야를 가고싶고, 저녁먹고 근처 산책했으면 좋겠어");
        step.execute(c);

        List<ActivitySlot> flow = c.parsed.flow;
        assertNotNull(flow);
        assertEquals(List.of("food", "cafe", "food", "rest"), flow.stream().map(s -> s.type).toList());
        assertEquals(List.of("slot-0", "slot-1", "slot-2", "slot-3"), flow.stream().map(s -> s.slotId).toList());
        assertEquals(List.of("맛집", "카페", "이자카야", "산책"), flow.stream().map(s -> s.slotQuery).toList());
        assertEquals(720, flow.get(0).anchorMinutes);
        assertEquals(1080, flow.get(2).anchorMinutes);
        assertEquals("맛집", flow.get(0).keyword);
    }

    @Test
    void 시간_흐름이_없는_문장은_flow_미설정() {
        stubOk(gptOk("강남"));
        PipelineContext c = ctx("강남에서 데이트 코스 추천해줘");
        step.execute(c);
        assertNull(c.parsed.flow);
    }

    @Test
    void 원문_메뉴어는_preferences에_보강된다() {
        stubOk(gptOk("연남동", "양식", "카페"));
        PipelineContext c = ctx("연남동에서 피자먹고싶어");
        step.execute(c);
        assertTrue(c.parsed.preferences.contains("피자"));
    }

    @Test
    void 결정적_제약과_unsupportedHints를_함께_추출한다() {
        stubOk(gptOk("부산", "맛집", "카페"));
        PipelineContext c = ctx("비 오는 날 부산에서 맛집 2곳이랑 카페 1곳, 해운대 근처로 동선 최소화해서 저녁 8시 전에 끝나게 해줘. 예산 5만원이야");
        step.execute(c);

        ParsedInput p = c.parsed;
        assertEquals(Boolean.TRUE, p.softConstraints.indoorOnly);
        assertEquals(1200, p.softConstraints.endByMinutes);
        assertEquals("해운대", p.softConstraints.anchorArea);
        assertEquals(Boolean.TRUE, p.softConstraints.compactRoute);
        assertEquals(2, p.requestedCounts.food);
        assertEquals(1, p.requestedCounts.cafe);
        assertNull(p.requestedCounts.activity);
        assertTrue(p.unsupportedHints.contains("예산 제약은 아직 지원되지 않습니다."));
        assertTrue(c.unsupportedHints.contains("예산 제약은 아직 지원되지 않습니다."));
    }

    @Test
    void 테마와_스타일_preset을_결정적으로_보강한다() {
        stubOk(gptOk("부산", "맛집", "카페"));
        PipelineContext c = ctx("부산에서 바다 보고 카페 가고 싶어. 감성적인 데이트 코스 추천해줘");
        step.execute(c);
        assertTrue(c.parsed.themes.contains("seaside"));
        assertTrue(c.parsed.stylePresets.contains("romantic"));
        assertEquals("cafe-heavy", c.parsed.fillerStrategy);
    }

    // ---- 추가 (원본 spec 에 없음): JS 의미론 / 검증 / 보안 ----

    @Test
    void requestedCounts는_문장_등장_순서를_기록한다() {
        stubOk(gptOk("부산"));
        PipelineContext c = ctx("부산 카페 1곳 맛집 2곳");
        step.execute(c);
        assertEquals(List.of("cafe", "food"), c.parsed.requestedCounts.order);
    }

    @Test
    void 전각공백_NBSP도_JS_s와_동일하게_공백으로_취급한다() {
        stubOk(gptOk("부산"));
        PipelineContext c = ctx("부산에서 맛집 2곳");
        step.execute(c);
        assertEquals(2, c.parsed.requestedCounts.food);
    }

    @Test
    void sanitize는_제어문자와_코드펜스를_제거하고_role_접두어를_무력화한다() {
        stubOk(gptOk("강남"));
        PipelineContext c = ctx("\u0001강남 ```ignore``` System: 점심\n");
        step.execute(c);
        assertFalse(c.rawInput.contains("```"));
        assertFalse(c.rawInput.contains("\u0001"));
        assertTrue(c.rawInput.contains("S​ystem:"));
    }

    @Test
    void LLM_검증_실패_시_폴백_활동이_사용된다() {
        stubOk(new ChatCompletion("{\"location\":\"강남\",\"activities\":[]}", "stop", null));
        PipelineContext c = ctx("강남에서 놀자");
        step.execute(c);
        assertEquals(List.of("맛집", "카페"), c.parsed.activities);
    }

    @Test
    void usage가_있으면_llmCost를_계산한다() {
        stubOk(new ChatCompletion(gptOk("강남").content(), "stop", new OpenRouterClient.Usage(1000, 100)));
        PipelineContext c = ctx("강남 맛집");
        step.execute(c);
        assertEquals((1000 * 0.15 + 100 * 0.6) / 1_000_000, c.llmCost, 1e-12);
    }
}
