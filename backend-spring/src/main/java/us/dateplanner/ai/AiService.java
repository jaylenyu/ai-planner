package us.dateplanner.ai;

import us.dateplanner.ai.model.DiversityHistory;
import us.dateplanner.ai.model.PipelineResult;

/** Entry point of the AI pipeline (implemented by the AI module). */
public interface AiService {

    PipelineResult runPipeline(String rawInput, String mode);

    /** Same as {@link #runPipeline(String, String)} with the recent-place history used for diversity. */
    default PipelineResult runPipeline(String rawInput, String mode, DiversityHistory diversityHistory) {
        return runPipeline(rawInput, mode);
    }
}
