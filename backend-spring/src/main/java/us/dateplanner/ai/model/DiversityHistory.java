package us.dateplanner.ai.model;

import java.util.HashMap;
import java.util.Map;

/** place-diversity.util.ts 의 DiversityHistory. */
public class DiversityHistory {
    public Map<String, Integer> placeCounts = new HashMap<>();
    public Map<String, Integer> chainCounts = new HashMap<>();

    public static DiversityHistory empty() {
        return new DiversityHistory();
    }
}
