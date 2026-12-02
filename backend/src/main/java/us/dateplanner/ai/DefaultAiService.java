package us.dateplanner.ai;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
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

/** ai.service.ts 포팅. */
@Service
public class DefaultAiService implements AiService {
    private static final Logger log = LoggerFactory.getLogger(DefaultAiService.class);

    private final ParseInputStep parseInputStep;
    private final ExtractIntentStep extractIntentStep;
    private final SearchPlacesStep searchPlacesStep;
    private final SelectCandidatesStep selectCandidatesStep;
    private final OptimizeRouteStep optimizeRouteStep;
    private final GenerateScheduleStep generateScheduleStep;

    public DefaultAiService(
            ParseInputStep parseInputStep,
            ExtractIntentStep extractIntentStep,
            SearchPlacesStep searchPlacesStep,
            SelectCandidatesStep selectCandidatesStep,
            OptimizeRouteStep optimizeRouteStep,
            GenerateScheduleStep generateScheduleStep) {
        this.parseInputStep = parseInputStep;
        this.extractIntentStep = extractIntentStep;
        this.searchPlacesStep = searchPlacesStep;
        this.selectCandidatesStep = selectCandidatesStep;
        this.optimizeRouteStep = optimizeRouteStep;
        this.generateScheduleStep = generateScheduleStep;
    }

    @Override
    public PipelineResult runPipeline(String rawInput, String mode) {
        return runPipeline(rawInput, mode, RunPipelineOptions.none());
    }

    @Override
    public PipelineResult runPipeline(String rawInput, String mode, RunPipelineOptions options) {
        long startTime = System.currentTimeMillis();
        PipelineContext ctx = new PipelineContext(rawInput, mode);
        if (options != null) {
            ctx.diversityHistory = options.diversityHistory();
            ctx.randomFn = options.randomFn();
        }

        log.info("[Pipeline] 시작: \"{}\" ({})", rawInput, mode);

        try {
            parseInputStep.execute(ctx);
            extractIntentStep.execute(ctx);
            searchPlacesStep.execute(ctx);
            selectCandidatesStep.execute(ctx);
            optimizeRouteStep.execute(ctx);
            generateScheduleStep.execute(ctx);
        } catch (RuntimeException err) {
            long elapsed = System.currentTimeMillis() - startTime;
            log.error("[Pipeline] 실패 ({}ms): {}", elapsed, err.getMessage());
            if (err instanceof ApiException api
                    && (api.getStatus() == HttpStatus.BAD_REQUEST
                            || api.getStatus() == HttpStatus.INTERNAL_SERVER_ERROR)) {
                throw api;
            }
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "일정 생성 중 오류가 발생했습니다. 다시 시도해주세요.");
        }

        long elapsed = System.currentTimeMillis() - startTime;

        if (ctx.scheduleItems == null || ctx.scheduleItems.isEmpty() || ctx.intent == null) {
            log.warn("[Pipeline] 빈 결과 ({}ms)", elapsed);
            throw ApiException.badRequest("일정을 생성할 수 없습니다. 지역과 활동을 좀 더 구체적으로 입력해주세요.");
        }

        log.info("[Pipeline] 완료 ({}ms): {}", elapsed, ctx.summary);

        int startMin = parseTimeToMin(ctx.intent.startTime);
        ScheduleItem lastItem = ctx.scheduleItems.get(ctx.scheduleItems.size() - 1);
        String[] parts = lastItem.time.split(" - ", -1);
        String endTimeStr = parts.length > 1 ? parts[1] : ctx.intent.endTime;
        int endMin = parseTimeToMin(endTimeStr);

        return new PipelineResult(
                ctx.summary,
                ctx.scheduleItems,
                ctx.polyline,
                endMin - startMin,
                ctx.unsupportedHints != null ? ctx.unsupportedHints : List.of(),
                ctx.llmCost != null ? ctx.llmCost : 0);
    }

    private static int parseTimeToMin(String timeStr) {
        String[] hm = timeStr.split(":");
        return Integer.parseInt(hm[0]) * 60 + Integer.parseInt(hm[1]);
    }
}
