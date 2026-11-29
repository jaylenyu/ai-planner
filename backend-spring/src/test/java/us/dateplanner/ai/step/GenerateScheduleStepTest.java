package us.dateplanner.ai.step;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static us.dateplanner.ai.step.Fx.intent;
import static us.dateplanner.ai.step.Fx.ordered;
import static us.dateplanner.ai.step.Fx.parsed;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import us.dateplanner.ai.model.PipelineContext;
import us.dateplanner.ai.model.SoftConstraints;

@DisplayName("GenerateScheduleStep")
class GenerateScheduleStepTest {

    @Test
    @DisplayName("점심/저녁 앵커를 10분 단위로 soft pin한다")
    void softPinsLunchAndDinnerAnchors() {
        GenerateScheduleStep step = new GenerateScheduleStep();
        PipelineContext ctx = new PipelineContext("부천 흐름 일정", "date");
        ctx.intent = intent("부천", 37.5, 126.8, "date");
        ctx.orderedPlaces = new ArrayList<>(List.of(
                ordered("slot-0", 1, "점심식당", 37.5001, 126.8001, "한식", "경기 부천", "food", 0.4, 10, 720, true),
                ordered("slot-1", 2, "예쁜카페", 37.5002, 126.8002, "카페", "경기 부천", "cafe", 0.4, 10, null, true),
                ordered("slot-2", 3, "저녁이자카야", 37.5003, 126.8003, "이자카야", "경기 부천", "food", 0.4, 10, 1080, true)));

        step.execute(ctx);

        assertTrue(ctx.scheduleItems.get(0).time.startsWith("12:00"));
        assertTrue(ctx.scheduleItems.get(2).time.startsWith("18:00"));
    }

    @Test
    @DisplayName("endByMinutes가 있으면 optional filler부터 제거한다")
    void dropsOptionalFillersFirstWhenEndByMinutes() {
        GenerateScheduleStep step = new GenerateScheduleStep();
        PipelineContext ctx = new PipelineContext("짧은 일정", "date");
        ctx.parsed = parsed("홍대", List.of("맛집", "카페", "산책"), List.of());
        ctx.parsed.softConstraints = new SoftConstraints();
        ctx.parsed.softConstraints.endByMinutes = 690;
        ctx.intent = intent("홍대", 37.55, 126.92, "date");
        ctx.orderedPlaces = new ArrayList<>(List.of(
                ordered("slot-0", 1, "점심식당", 37.5501, 126.9201, "한식", "서울", "food", 0.5, 10, null, true),
                ordered("slot-1", 2, "카페", 37.5502, 126.9202, "카페", "서울", "cafe", 0.5, 10, null, false),
                ordered("slot-2", 3, "산책로", 37.5503, 126.9203, "공원", "서울", "rest", 0.5, 10, null, false)));

        step.execute(ctx);

        assertEquals(List.of("점심식당"), ctx.scheduleItems.stream().map(i -> i.name).toList());
        assertEquals(List.of(), ctx.unsupportedHints == null ? List.of() : ctx.unsupportedHints);
    }

    @Test
    @DisplayName("durationCap과 앵커가 충돌하면 unsupportedHint를 남긴다")
    void durationCapAnchorConflictAddsHint() {
        GenerateScheduleStep step = new GenerateScheduleStep();
        PipelineContext ctx = new PipelineContext("3시간 안에 끝나는 일정", "date");
        ctx.parsed = parsed("부천", List.of("맛집", "저녁"), List.of());
        ctx.parsed.softConstraints = new SoftConstraints();
        ctx.parsed.softConstraints.durationCapMinutes = 180;
        ctx.intent = intent("부천", 37.5, 126.8, "date");
        ctx.orderedPlaces = new ArrayList<>(List.of(
                ordered("slot-0", 1, "점심식당", 37.5001, 126.8001, "한식", "경기 부천", "food", 0.4, 10, 720, true),
                ordered("slot-1", 2, "저녁이자카야", 37.5002, 126.8002, "이자카야", "경기 부천", "food", 0.4, 10, 1080, true)));

        step.execute(ctx);

        assertTrue(ctx.unsupportedHints.contains("180분 이내 요청이 시간 앵커와 충돌해 반영되지 않았습니다."));
    }
}
