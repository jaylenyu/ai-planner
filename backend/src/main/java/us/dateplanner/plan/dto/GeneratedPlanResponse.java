package us.dateplanner.plan.dto;

import java.util.List;
import us.dateplanner.ai.model.ScheduleItem;

/**
 * POST /plan/generate and /plan/save: planId set. POST /plan/preview: draftId set (the unused one is omitted,
 * workspace is null for preview).
 */
@com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
public record GeneratedPlanResponse(
        String planId,
        String draftId,
        String summary,
        List<ScheduleItem> items,
        List<double[]> polyline,
        int totalDurationMin,
        List<String> unsupportedHints,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS)
        PlanResponse.WorkspaceBrief workspace) {}
