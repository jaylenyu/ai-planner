package us.dateplanner.ai.model;

import java.util.List;
import java.util.Map;
import java.util.function.DoubleSupplier;

/** pipeline-result.interface.ts 의 PipelineContext. 단계들이 필드를 채워 나가는 가변 컨텍스트. */
public class PipelineContext {
    public String rawInput;
    /** date | trip */
    public String mode;
    /** 요청 단위 랜덤 함수 (null 이면 Math.random 사용) */
    public DoubleSupplier randomFn;
    public DiversityHistory diversityHistory;
    public ParsedInput parsed;
    public IntentPayload intent;
    public List<LocationCandidateLog> locationCandidates;
    /** registry miss였지만 winner가 된 raw 토큰. extract-intent에서 geocode 확인 후 alias 학습에 사용. */
    public String unrecognizedLocationToken;
    /** slotId -> 후보. 키 삽입 순서를 유지하는 Map(LinkedHashMap)을 사용할 것. */
    public Map<String, List<PlaceResult>> rawPlaces;
    public Map<String, List<PlaceResult>> candidates;
    public List<OrderedPlace> orderedPlaces;
    public List<ScheduleItem> scheduleItems;
    /** [lat, lng] 쌍 */
    public List<double[]> polyline;
    public String summary;
    public List<String> unsupportedHints;
    public Double llmCost;

    public PipelineContext() {}

    public PipelineContext(String rawInput, String mode) {
        this.rawInput = rawInput;
        this.mode = mode;
    }

    /** ctx.randomFn ? ctx.randomFn() : Math.random() */
    public double rand() {
        return randomFn != null ? randomFn.getAsDouble() : Math.random();
    }
}
