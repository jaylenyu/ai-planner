package us.dateplanner.ai.model;

import java.util.List;

/** pipeline-result.interface.ts 의 PipelineResult. */
public record PipelineResult(
        String summary,
        List<ScheduleItem> items,
        List<double[]> polyline,
        int totalDurationMin,
        List<String> unsupportedHints,
        double llmCost) {}
