package us.dateplanner.ai;

import java.util.function.DoubleSupplier;
import us.dateplanner.ai.model.DiversityHistory;

/** ai.service.ts 의 RunPipelineOptions (둘 다 null 허용). */
public record RunPipelineOptions(DiversityHistory diversityHistory, DoubleSupplier randomFn) {
    public static RunPipelineOptions none() {
        return new RunPipelineOptions(null, null);
    }
}
