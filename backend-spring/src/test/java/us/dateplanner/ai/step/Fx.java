package us.dateplanner.ai.step;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import us.dateplanner.ai.model.ActivityIntent;
import us.dateplanner.ai.model.IntentPayload;
import us.dateplanner.ai.model.OrderedPlace;
import us.dateplanner.ai.model.ParsedInput;
import us.dateplanner.ai.model.PlaceResult;

/** 테스트 픽스처 빌더 (jest spec 의 객체 리터럴 대응). */
final class Fx {
    private Fx() {}

    static PlaceResult place(String name, double lat, double lng, String category, String address, String source) {
        return new PlaceResult(name, lat, lng, category, address, source);
    }

    static PlaceResult place(String name, double lat, double lng, String category, String address, String source, Double score) {
        PlaceResult p = place(name, lat, lng, category, address, source);
        p.score = score;
        return p;
    }

    static ActivityIntent activity(String slotId, String type, String slotQuery, String naverQuery) {
        return new ActivityIntent(slotId, type, slotQuery, naverQuery);
    }

    static IntentPayload intent(String location, double lat, double lng, String mode, ActivityIntent... activities) {
        IntentPayload i = new IntentPayload();
        i.location = location;
        i.searchLocation = location;
        i.lat = lat;
        i.lng = lng;
        i.mode = mode;
        i.activities = new ArrayList<>(Arrays.asList(activities));
        i.startTime = "10:00";
        i.endTime = "20:00";
        return i;
    }

    static ParsedInput parsed(String location, List<String> activities, List<String> preferences) {
        ParsedInput p = new ParsedInput();
        p.location = location;
        p.activities = activities;
        p.timeOfDay = "full-day";
        p.preferences = preferences;
        return p;
    }

    /** JS 객체의 키 삽입 순서를 보존하는 Map. entries 는 slotId, List<PlaceResult> 쌍. */
    @SafeVarargs
    static Map<String, List<PlaceResult>> slots(Map.Entry<String, List<PlaceResult>>... entries) {
        Map<String, List<PlaceResult>> m = new LinkedHashMap<>();
        for (Map.Entry<String, List<PlaceResult>> e : entries) m.put(e.getKey(), e.getValue());
        return m;
    }

    static Map.Entry<String, List<PlaceResult>> slot(String id, PlaceResult... places) {
        return Map.entry(id, new ArrayList<>(Arrays.asList(places)));
    }

    static OrderedPlace ordered(
            String slotId, int order, String name, double lat, double lng, String category, String address,
            String type, double distanceFromPrev, int travelMinutes, Integer anchorMinutes, Boolean required) {
        OrderedPlace p = new OrderedPlace();
        p.slotId = slotId;
        p.order = order;
        p.name = name;
        p.lat = lat;
        p.lng = lng;
        p.category = category;
        p.address = address;
        p.type = type;
        p.distanceFromPrev = distanceFromPrev;
        p.travelMinutes = travelMinutes;
        p.anchorMinutes = anchorMinutes;
        p.required = required;
        return p;
    }
}
