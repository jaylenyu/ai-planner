package us.dateplanner.ai.step;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static us.dateplanner.ai.step.Fx.activity;
import static us.dateplanner.ai.step.Fx.intent;
import static us.dateplanner.ai.step.Fx.place;
import static us.dateplanner.ai.step.Fx.slot;
import static us.dateplanner.ai.step.Fx.slots;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import us.dateplanner.ai.model.ActivityIntent;
import us.dateplanner.ai.model.PipelineContext;

@DisplayName("OptimizeRouteStep")
class OptimizeRouteStepTest {

    private static ActivityIntent act(
            String slotId, String type, String slotQuery, String naverQuery, Integer anchor, boolean locked) {
        ActivityIntent a = activity(slotId, type, slotQuery, naverQuery);
        a.anchorMinutes = anchor;
        if (locked) a.orderLocked = true;
        a.required = true;
        return a;
    }

    private static List<String> names(PipelineContext ctx) {
        return ctx.orderedPlaces.stream().map(p -> p.name).toList();
    }

    @Test
    @DisplayName("흐름 모드에서는 slot 순서를 그대로 유지한다")
    void flowModeKeepsSlotOrder() {
        OptimizeRouteStep step = new OptimizeRouteStep();
        PipelineContext ctx = new PipelineContext("부천 흐름 일정", "date");
        ctx.intent = intent("부천", 37.5, 126.8, "date",
                act("slot-0", "food", "맛집", "부천 맛집", 720, true),
                act("slot-1", "cafe", "카페", "부천 카페", null, true),
                act("slot-2", "food", "이자카야", "부천 이자카야", 1080, true));
        ctx.candidates = slots(
                slot("slot-0", place("점심식당", 37.5001, 126.8001, "한식", "경기 부천", "naver")),
                slot("slot-1", place("예쁜카페", 37.5002, 126.8002, "카페", "경기 부천", "naver")),
                slot("slot-2", place("저녁이자카야", 37.5003, 126.8003, "이자카야", "경기 부천", "naver")));

        step.execute(ctx);

        assertEquals(List.of("점심식당", "예쁜카페", "저녁이자카야"), names(ctx));
        assertEquals(1080, ctx.orderedPlaces.get(2).anchorMinutes);
    }

    @Test
    @DisplayName("non-flow 경로 최적화에서는 randomFn을 사용한다")
    void nonFlowUsesRandomFn() {
        OptimizeRouteStep step = new OptimizeRouteStep();
        AtomicInteger calls = new AtomicInteger();
        PipelineContext ctx = new PipelineContext("홍대 하루 일정", "date");
        ctx.randomFn = () -> {
            calls.incrementAndGet();
            return 0.42;
        };
        ctx.intent = intent("홍대", 37.5512, 126.9255, "date",
                act("slot-0", "food", "맛집", "홍대 맛집", null, false),
                act("slot-1", "cafe", "카페", "홍대 카페", null, false),
                act("slot-2", "activity", "쇼핑", "홍대 쇼핑", null, false),
                act("slot-3", "rest", "산책", "홍대 산책", null, false));
        ctx.candidates = slots(
                slot("slot-0", place("F", 37.552, 126.926, "food", "서울", "naver")),
                slot("slot-1", place("C", 37.553, 126.927, "cafe", "서울", "kakao")),
                slot("slot-2", place("A", 37.549, 126.923, "activity", "서울", "naver")),
                slot("slot-3", place("R", 37.55, 126.928, "rest", "서울", "naver")));

        step.execute(ctx);

        assertTrue(calls.get() > 0);
        assertEquals(4, ctx.orderedPlaces.size());
    }

    @Test
    @DisplayName("slot별 여러 후보 중 전체 동선이 좋은 조합을 선택한다")
    void picksBestOverallRouteCombination() {
        OptimizeRouteStep step = new OptimizeRouteStep();
        PipelineContext ctx = new PipelineContext("서울 일정", "date");
        ctx.randomFn = () -> 0;
        ctx.intent = intent("서울", 37.5, 127, "date",
                act("slot-0", "food", "맛집", "서울 맛집", null, false),
                act("slot-1", "cafe", "카페", "서울 카페", null, false));
        ctx.candidates = slots(
                slot("slot-0",
                        place("점수높지만먼식당", 38.1, 127.7, "food", "강원", "naver", 5.0),
                        place("가까운식당", 37.5005, 127.0005, "food", "서울", "kakao", 1.0)),
                slot("slot-1", place("가까운카페", 37.501, 127.001, "cafe", "서울", "naver", 1.0)));

        step.execute(ctx);

        assertTrue(names(ctx).contains("가까운식당"));
        assertFalse(names(ctx).contains("점수높지만먼식당"));
    }

    @Test
    @DisplayName("중복 후보만 있는 slot도 건너뛰지 않고 대체 조합을 우선한다")
    void duplicateOnlySlotNotSkipped() {
        OptimizeRouteStep step = new OptimizeRouteStep();
        PipelineContext ctx = new PipelineContext("서울 흐름 일정", "date");
        ctx.randomFn = () -> 0;
        ctx.intent = intent("서울", 37.5, 127, "date",
                act("slot-0", "food", "맛집", "서울 맛집", null, true),
                act("slot-1", "activity", "전시", "서울 전시", null, true),
                act("slot-2", "cafe", "카페", "서울 카페", null, true));
        ctx.candidates = slots(
                slot("slot-0",
                        place("공유장소", 37.5, 127, "food", "서울", "naver", 5.0),
                        place("대체식당", 37.5001, 127.0001, "food", "서울", "kakao", 4.0)),
                slot("slot-1", place("공유장소", 37.5, 127, "activity", "서울", "naver", 1.0)),
                slot("slot-2", place("카페", 37.5002, 127.0002, "cafe", "서울", "naver", 1.0)));

        step.execute(ctx);

        assertEquals(List.of("대체식당", "공유장소", "카페"), names(ctx));
    }
}
