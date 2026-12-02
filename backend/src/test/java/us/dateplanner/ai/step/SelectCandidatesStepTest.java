package us.dateplanner.ai.step;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static us.dateplanner.ai.step.Fx.activity;
import static us.dateplanner.ai.step.Fx.intent;
import static us.dateplanner.ai.step.Fx.parsed;
import static us.dateplanner.ai.step.Fx.place;
import static us.dateplanner.ai.step.Fx.slot;
import static us.dateplanner.ai.step.Fx.slots;

import java.util.List;
import java.util.function.DoubleSupplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import us.dateplanner.ai.model.ActivityIntent;
import us.dateplanner.ai.model.DiversityHistory;
import us.dateplanner.ai.model.PipelineContext;
import us.dateplanner.ai.model.PlaceResult;

@DisplayName("SelectCandidatesStep")
class SelectCandidatesStepTest {

    private static PipelineContext makeCtx(DoubleSupplier randomFn) {
        PipelineContext ctx = new PipelineContext("테스트", "date");
        ctx.randomFn = randomFn;
        ActivityIntent a = activity("slot-0", "food", "한식", "홍대 한식 맛집");
        a.required = true;
        ctx.intent = intent("홍대", 37.5512, 126.9255, "date", a);
        ctx.rawPlaces = slots(slot("slot-0",
                place("A식당", 37.5513, 126.9256, "한식", "서울", "naver"),
                place("B식당", 37.5511, 126.9254, "한식", "서울", "kakao"),
                place("C식당", 37.5514, 126.9257, "한식", "서울", "naver")));
        return ctx;
    }

    private static String firstName(PipelineContext ctx, String slotId) {
        return ctx.candidates.get(slotId).get(0).name;
    }

    @Test
    @DisplayName("같은 후보군에서도 randomFn 값에 따라 선택 결과가 달라진다")
    void randomFnChangesSelection() {
        SelectCandidatesStep step = new SelectCandidatesStep();
        PipelineContext ctxLow = makeCtx(() -> 0);
        PipelineContext ctxHigh = makeCtx(() -> 0.99);

        step.execute(ctxLow);
        step.execute(ctxHigh);

        assertNotEquals(firstName(ctxLow, "slot-0"), firstName(ctxHigh, "slot-0"));
    }

    @Test
    @DisplayName("slot별로 여러 후보를 보존한다")
    void keepsMultipleCandidatesPerSlot() {
        SelectCandidatesStep step = new SelectCandidatesStep();
        PipelineContext ctx = makeCtx(() -> 0);

        step.execute(ctx);

        assertEquals(3, ctx.candidates.get("slot-0").size());
    }

    @Test
    @DisplayName("점수 차이가 작으면 상위 후보군 안에서 가중 랜덤 선택한다")
    void weightedRandomWithinTopBand() {
        SelectCandidatesStep step = new SelectCandidatesStep();
        // base 는 두 ctx 가 공유하는 입력 (원본의 { ...base, randomFn } 얕은 복사와 동일하게 intent/rawPlaces 를 공유)
        PipelineContext ctxLow = baseForWeighted();
        PipelineContext ctxHigh = baseForWeighted();
        ctxLow.randomFn = () -> 0.0;
        ctxHigh.randomFn = () -> 0.99;

        step.execute(ctxLow);
        step.execute(ctxHigh);

        assertEquals("가까운카페", firstName(ctxLow, "slot-0"));
        assertEquals("조금먼카페", firstName(ctxHigh, "slot-0"));
    }

    private static PipelineContext baseForWeighted() {
        PipelineContext ctx = new PipelineContext("테스트", "date");
        ctx.parsed = parsed("홍대", List.of("카페"), List.of());
        ActivityIntent a = activity("slot-0", "cafe", "카페", "홍대 카페");
        a.required = true;
        ctx.intent = intent("홍대", 37.5512, 126.9255, "date", a);
        ctx.rawPlaces = slots(slot("slot-0",
                place("가까운카페", 37.5512, 126.9255, "카페", "서울", "naver"),
                place("조금먼카페", 37.5528, 126.9271, "카페", "서울", "kakao"),
                place("훨씬먼카페", 37.567, 126.942, "카페", "서울", "naver")));
        return ctx;
    }

    @Test
    @DisplayName("food preference와 이름이 일치하는 후보를 우선 선택한다")
    void prefersFoodPreferenceNameMatch() {
        SelectCandidatesStep step = new SelectCandidatesStep();
        PipelineContext ctx = new PipelineContext("테스트", "date");
        ctx.randomFn = () -> 0;
        ctx.parsed = parsed("연남동", List.of("양식"), List.of("피자"));
        ActivityIntent a = activity("slot-0", "food", "피자", "연남동 피자 레스토랑");
        a.required = true;
        ctx.intent = intent("연남동", 37.5512, 126.9255, "date", a);
        ctx.rawPlaces = slots(slot("slot-0",
                place("이삭토스트 연남점", 37.5513, 126.9256, "토스트", "서울", "naver"),
                place("피자스쿨 연남점", 37.5513, 126.9256, "피자", "서울", "naver")));

        step.execute(ctx);

        assertEquals("피자스쿨 연남점", firstName(ctx, "slot-0"));
    }

    @Test
    @DisplayName("영화 슬롯에서는 영화관 계열 장소만 우선 선택한다")
    void movieSlotPrefersCinemas() {
        SelectCandidatesStep step = new SelectCandidatesStep();
        PipelineContext ctx = new PipelineContext("영화 보고 싶어", "date");
        ctx.randomFn = () -> 0;
        ctx.parsed = parsed("홍대", List.of("영화"), List.of());
        ActivityIntent a = activity("slot-0", "activity", "영화", "홍대 CGV 롯데시네마 메가박스 영화관");
        a.subtype = "movie";
        a.required = true;
        ctx.intent = intent("홍대", 37.5512, 126.9255, "date", a);
        ctx.rawPlaces = slots(slot("slot-0",
                place("펀치박스 복싱 스튜디오", 37.5512, 126.9255, "스포츠,오락 > 복싱", "서울", "naver"),
                place("CGV 홍대", 37.5514, 126.9258, "문화,예술 > 영화관", "서울", "naver")));

        step.execute(ctx);

        assertEquals("CGV 홍대", firstName(ctx, "slot-0"));
    }

    @Test
    @DisplayName("strict activity subtype에 맞는 후보가 없으면 슬롯을 제외하고 힌트를 남긴다")
    void strictSubtypeNoMatchExcludesSlotWithHint() {
        SelectCandidatesStep step = new SelectCandidatesStep();
        PipelineContext ctx = new PipelineContext("홍대에서 영화 보고 싶어", "date");
        ctx.randomFn = () -> 0;
        ctx.parsed = parsed("홍대", List.of("영화"), List.of());
        ActivityIntent a = activity("slot-0", "activity", "영화", "홍대 CGV 롯데시네마 메가박스 영화관");
        a.subtype = "movie";
        a.required = true;
        ctx.intent = intent("홍대", 37.5512, 126.9255, "date", a);
        ctx.rawPlaces = slots(slot("slot-0",
                place("펀치박스 복싱 스튜디오", 37.5512, 126.9255, "스포츠,오락 > 복싱", "서울", "naver")));

        step.execute(ctx);

        assertNull(ctx.candidates.get("slot-0"));
        assertTrue(ctx.unsupportedHints.contains("영화에 맞는 장소를 찾지 못해 추천에서 제외됐습니다."));
    }

    @Test
    @DisplayName("food 후보에서는 카페성 장소를 우선 제외한다")
    void foodExcludesCafeLike() {
        SelectCandidatesStep step = new SelectCandidatesStep();
        PipelineContext ctx = new PipelineContext("테스트", "date");
        ctx.randomFn = () -> 0;
        ctx.parsed = parsed("양평", List.of("맛집"), List.of("해장국"));
        ActivityIntent a = activity("slot-0", "food", "해장국", "양평 해장국");
        a.required = true;
        ctx.intent = intent("양평", 37.55, 127.1, "date", a);
        ctx.rawPlaces = slots(slot("slot-0",
                place("구벼울", 37.5501, 127.1001, "카페", "경기 양평", "naver"),
                place("양평해장국", 37.5502, 127.1002, "해장국", "경기 양평", "naver")));

        step.execute(ctx);

        assertEquals("양평해장국", firstName(ctx, "slot-0"));
    }

    @Test
    @DisplayName("넓은 지역에서는 더 큰 반경으로 자동 완화한다")
    void relaxesRadiusInWideRegion() {
        SelectCandidatesStep step = new SelectCandidatesStep();
        PipelineContext ctx = new PipelineContext("테스트", "date");
        ctx.randomFn = () -> 0;
        ctx.parsed = parsed("양평", List.of("맛집", "카페", "산책"), List.of());
        ActivityIntent a0 = activity("slot-0", "food", "해장국", "양평 해장국");
        a0.required = true;
        ActivityIntent a1 = activity("slot-1", "cafe", "카페", "양평 카페");
        a1.required = true;
        ActivityIntent a2 = activity("slot-2", "rest", "산책", "양평 산책");
        a2.required = true;
        ctx.intent = intent("양평", 37.55, 127.1, "date", a0, a1, a2);
        ctx.rawPlaces = slots(
                slot("slot-0", place("양평해장국", 37.55, 127.1, "해장국", "경기 양평", "naver")),
                slot("slot-1", place("멀리있는카페", 37.55, 127.19, "카페", "경기 양평", "naver")),
                slot("slot-2", place("양평산책로", 37.55, 126.99, "공원", "경기 양평", "naver")));

        step.execute(ctx);

        assertEquals("멀리있는카페", firstName(ctx, "slot-1"));
        assertEquals("양평산책로", firstName(ctx, "slot-2"));
    }

    @Test
    @DisplayName("unique 스타일에서는 체인 카페를 감점한다")
    void penalizesChainCafeInUniqueStyle() {
        SelectCandidatesStep step = new SelectCandidatesStep();
        PipelineContext ctx = new PipelineContext("테스트", "date");
        ctx.randomFn = () -> 0;
        ctx.parsed = parsed("성수동", List.of("카페"), List.of());
        ctx.parsed.chainPenalty = true;
        ActivityIntent a = activity("slot-0", "cafe", "카페", "성수동 카페");
        a.required = true;
        ctx.intent = intent("성수동", 37.544, 127.055, "date", a);
        ctx.rawPlaces = slots(slot("slot-0",
                place("스타벅스 성수점", 37.5441, 127.0551, "카페", "서울 성수동", "naver"),
                place("로컬카페 성수", 37.5442, 127.0552, "카페", "서울 성수동", "naver")));

        step.execute(ctx);

        assertEquals("로컬카페 성수", firstName(ctx, "slot-0"));
    }

    @Test
    @DisplayName("최근 같은 입력에서 추천된 장소를 감점한다")
    void penalizesRecentlyRecommended() {
        SelectCandidatesStep step = new SelectCandidatesStep();
        PipelineContext ctx = makeCtx(() -> 0);
        ctx.diversityHistory = new DiversityHistory();
        ctx.diversityHistory.placeCounts.put("a식당", 1);

        step.execute(ctx);

        assertEquals("B식당", firstName(ctx, "slot-0"));
        assertTrue(ctx.candidates.get("slot-0").stream().map(p -> p.name).toList().contains("A식당"));
    }

    @Test
    @DisplayName("후보가 부족하면 최근 추천 장소라도 제외하지 않는다")
    void doesNotExcludeRecentWhenScarce() {
        SelectCandidatesStep step = new SelectCandidatesStep();
        PipelineContext ctx = makeCtx(() -> 0);
        PlaceResult only = ctx.rawPlaces.get("slot-0").get(0);
        ctx.rawPlaces = slots(slot("slot-0", only));
        ctx.diversityHistory = new DiversityHistory();
        ctx.diversityHistory.placeCounts.put("a식당", 5);

        step.execute(ctx);

        assertEquals("A식당", firstName(ctx, "slot-0"));
    }
}
