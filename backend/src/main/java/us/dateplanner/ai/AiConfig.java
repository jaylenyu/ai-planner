package us.dateplanner.ai;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import us.dateplanner.ai.step.GenerateScheduleStep;
import us.dateplanner.ai.step.OptimizeRouteStep;
import us.dateplanner.ai.step.SelectCandidatesStep;

/** 순수 로직 단계(상태 없음)를 빈으로 등록 (AiModule providers). */
@Configuration
public class AiConfig {
    @Bean
    SelectCandidatesStep selectCandidatesStep() {
        return new SelectCandidatesStep();
    }

    @Bean
    OptimizeRouteStep optimizeRouteStep() {
        return new OptimizeRouteStep();
    }

    @Bean
    GenerateScheduleStep generateScheduleStep() {
        return new GenerateScheduleStep();
    }
}
