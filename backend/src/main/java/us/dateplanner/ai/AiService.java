package us.dateplanner.ai;

import us.dateplanner.ai.model.DiversityHistory;
import us.dateplanner.ai.model.PipelineResult;

/** ai.service.ts 의 공개 API. 구현: {@link DefaultAiService}. mode 는 "date" | "trip". */
public interface AiService {
    PipelineResult runPipeline(String rawInput, String mode);

    PipelineResult runPipeline(String rawInput, String mode, RunPipelineOptions options);

    /** 최근 추천 장소 이력(다양성 보정)만 넘기는 편의 오버로드. */
    default PipelineResult runPipeline(String rawInput, String mode, DiversityHistory diversityHistory) {
        return runPipeline(rawInput, mode, new RunPipelineOptions(diversityHistory, null));
    }
}
