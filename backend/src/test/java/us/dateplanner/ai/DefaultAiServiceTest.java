package us.dateplanner.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import us.dateplanner.ai.model.IntentPayload;
import us.dateplanner.ai.model.PipelineContext;
import us.dateplanner.ai.model.PipelineResult;
import us.dateplanner.ai.model.ScheduleItem;
import us.dateplanner.ai.step.ExtractIntentStep;
import us.dateplanner.ai.step.GenerateScheduleStep;
import us.dateplanner.ai.step.OptimizeRouteStep;
import us.dateplanner.ai.step.ParseInputStep;
import us.dateplanner.ai.step.SearchPlacesStep;
import us.dateplanner.ai.step.SelectCandidatesStep;
import us.dateplanner.common.ApiException;

class DefaultAiServiceTest {
    private ParseInputStep parse;
    private ExtractIntentStep extract;
    private SearchPlacesStep search;
    private SelectCandidatesStep select;
    private OptimizeRouteStep optimize;
    private GenerateScheduleStep generate;
    private DefaultAiService service;

    @BeforeEach
    void setUp() {
        parse = mock(ParseInputStep.class);
        extract = mock(ExtractIntentStep.class);
        search = mock(SearchPlacesStep.class);
        select = mock(SelectCandidatesStep.class);
        optimize = mock(OptimizeRouteStep.class);
        generate = mock(GenerateScheduleStep.class);
        service = new DefaultAiService(parse, extract, search, select, optimize, generate);
    }

    @Test
    void 정상_흐름은_마지막_아이템_종료시각으로_총_소요시간을_계산한다() {
        doAnswer(inv -> {
            PipelineContext c = inv.getArgument(0);
            c.intent = new IntentPayload();
            c.intent.startTime = "10:00";
            c.intent.endTime = "20:00";
            return null;
        }).when(extract).execute(any());
        doAnswer(inv -> {
            PipelineContext c = inv.getArgument(0);
            ScheduleItem a = new ScheduleItem();
            a.time = "10:00 - 11:30";
            ScheduleItem b = new ScheduleItem();
            b.time = "12:00 - 13:30";
            c.scheduleItems = List.of(a, b);
            c.summary = "요약";
            c.polyline = List.of();
            c.llmCost = 0.5;
            return null;
        }).when(generate).execute(any());

        PipelineResult r = service.runPipeline("입력", "date");

        assertEquals(210, r.totalDurationMin());
        assertEquals(0.5, r.llmCost());
        assertEquals("요약", r.summary());
        assertEquals(List.of(), r.unsupportedHints());
    }

    @Test
    void 일반_예외는_500_고정_메시지로_감싼다() {
        doThrow(new IllegalStateException("boom")).when(search).execute(any());
        ApiException e = assertThrows(ApiException.class, () -> service.runPipeline("x", "date"));
        assertEquals(500, e.getStatus().value());
        assertEquals("일정 생성 중 오류가 발생했습니다. 다시 시도해주세요.", e.getMessage());
    }

    @Test
    void BadRequest는_그대로_전달한다() {
        doThrow(ApiException.badRequest("인식 가능한 활동이 없습니다.")).when(extract).execute(any());
        ApiException e = assertThrows(ApiException.class, () -> service.runPipeline("x", "date"));
        assertEquals(400, e.getStatus().value());
        assertEquals("인식 가능한 활동이 없습니다.", e.getMessage());
    }

    @Test
    void 결과가_비면_400() {
        ApiException e = assertThrows(ApiException.class, () -> service.runPipeline("x", "date"));
        assertEquals("일정을 생성할 수 없습니다. 지역과 활동을 좀 더 구체적으로 입력해주세요.", e.getMessage());
    }
}
