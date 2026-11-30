package us.dateplanner.ai.step;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import us.dateplanner.ai.model.IntentPayload;
import us.dateplanner.ai.model.OrderedPlace;
import us.dateplanner.ai.model.PipelineContext;
import us.dateplanner.ai.model.ScheduleItem;
import us.dateplanner.ai.model.SoftConstraints;

/** generate-schedule.step.ts 포팅. */
public class GenerateScheduleStep {
    private static final Logger log = LoggerFactory.getLogger(GenerateScheduleStep.class);

    private static final Map<String, Integer> DWELL_MINUTES =
            Map.of("food", 90, "cafe", 45, "activity", 90, "attraction", 90, "rest", 30);

    private static final Map<String, String> TYPE_LABELS =
            Map.of("food", "식사", "cafe", "카페", "activity", "액티비티", "attraction", "관광", "rest", "휴식");

    private static int parseTime(String timeStr) {
        String[] parts = timeStr.split(":");
        return Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1]);
    }

    /** JS: floor(total/60) % 24, total % 60 (음수에서도 JS와 동일하게 floorDiv + 부호 유지 나머지) */
    private static String formatTime(int totalMin) {
        int h = Math.floorDiv(totalMin, 60) % 24;
        int m = totalMin % 60;
        return pad2(h) + ":" + pad2(m);
    }

    private static String pad2(int v) {
        String s = Integer.toString(v);
        return s.length() >= 2 ? s : "0" + s;
    }

    private static int roundUpToTen(int minutes) {
        return (int) (Math.ceil(minutes / 10.0) * 10);
    }

    private static void addHint(List<String> target, String message) {
        if (!target.contains(message)) target.add(message);
    }

    private record Build(List<ScheduleItem> items, int endMin) {}

    public void execute(PipelineContext ctx) {
        IntentPayload intent = ctx.intent;
        List<OrderedPlace> places = new ArrayList<>(ctx.orderedPlaces != null ? ctx.orderedPlaces : List.of());
        SoftConstraints softConstraints = ctx.parsed != null ? ctx.parsed.softConstraints : null;
        ctx.unsupportedHints = new ArrayList<>(ctx.unsupportedHints != null ? ctx.unsupportedHints : List.of());
        String modeLabel = "date".equals(intent.mode) ? "데이트" : "당일치기";

        if (places.isEmpty()) {
            ctx.scheduleItems = new ArrayList<>();
            ctx.polyline = new ArrayList<>();
            ctx.summary = intent.location + " " + modeLabel + " — 일정 없음";
            log.warn("일정 생성 대상 장소가 없습니다.");
            return;
        }

        int startMin = parseTime(intent.startTime);
        Integer durationCap = softConstraints != null ? softConstraints.durationCapMinutes : null;
        Integer durationLimitEnd = durationCap != null ? Integer.valueOf(startMin + durationCap) : null;

        Integer activeDurationLimit = durationLimitEnd;
        if (activeDurationLimit != null) {
            boolean conflict = false;
            for (OrderedPlace place : places) {
                if (Boolean.TRUE.equals(place.required)
                        && place.anchorMinutes != null
                        && place.anchorMinutes > activeDurationLimit) {
                    conflict = true;
                    break;
                }
            }
            if (conflict) {
                addHint(ctx.unsupportedHints, durationCap + "분 이내 요청이 시간 앵커와 충돌해 반영되지 않았습니다.");
                durationLimitEnd = null;
            }
        }

        Build build = buildSchedule(places, intent.startTime);
        List<Integer> endTargets = new ArrayList<>();
        if (softConstraints != null && softConstraints.endByMinutes != null) {
            endTargets.add(softConstraints.endByMinutes);
        }
        if (durationLimitEnd != null) endTargets.add(durationLimitEnd);
        Integer enforcedEnd = null;
        for (int t : endTargets) {
            if (enforcedEnd == null || t < enforcedEnd) enforcedEnd = t;
        }

        if (enforcedEnd != null) {
            while (build.endMin() > enforcedEnd) {
                int droppableIndex = findLastDroppableIndex(places);
                if (droppableIndex < 0) break;
                places.remove(droppableIndex);
                build = buildSchedule(places, intent.startTime);
            }

            if (softConstraints != null
                    && softConstraints.endByMinutes != null
                    && build.endMin() > softConstraints.endByMinutes) {
                addHint(ctx.unsupportedHints, formatTime(softConstraints.endByMinutes) + " 전 종료 요청이 반영되지 않았습니다.");
            }

            if (durationLimitEnd != null && build.endMin() > durationLimitEnd) {
                addHint(ctx.unsupportedHints, durationCap + "분 이내 요청이 반영되지 않았습니다.");
            }
        }

        ctx.scheduleItems = build.items();
        ctx.polyline = new ArrayList<>();
        for (OrderedPlace place : places) ctx.polyline.add(new double[] {place.lat, place.lng});

        StringBuilder typeList = new StringBuilder();
        for (int i = 0; i < build.items().size(); i++) {
            if (i > 0) typeList.append(", ");
            String type = build.items().get(i).type;
            typeList.append(TYPE_LABELS.getOrDefault(type, type));
        }
        ctx.summary = intent.location + " " + modeLabel + " — " + typeList;

        int totalMin = build.endMin() - parseTime(intent.startTime);
        log.info("일정 생성 완료: {}개 장소, 총 {}분", build.items().size(), totalMin);
    }

    private int findLastDroppableIndex(List<OrderedPlace> places) {
        for (int index = places.size() - 1; index >= 0; index -= 1) {
            if (!Boolean.TRUE.equals(places.get(index).required)) return index;
        }
        return -1;
    }

    private Build buildSchedule(List<OrderedPlace> places, String startTime) {
        int currentMin = parseTime(startTime);
        List<ScheduleItem> items = new ArrayList<>();
        int lastFoodEndMin = -1;
        final int foodGapMin = 240;

        for (OrderedPlace place : places) {
            currentMin = roundUpToTen(currentMin);

            if (!items.isEmpty()) {
                currentMin += place.travelMinutes + 10;
                currentMin = roundUpToTen(currentMin);
            }

            if (place.anchorMinutes != null) {
                currentMin = Math.max(currentMin, roundUpToTen(place.anchorMinutes));
                if (currentMin - place.anchorMinutes > 40) {
                    log.warn("[{}] 시간 앵커 미스: {} {} → {}", place.slotId, place.name,
                            formatTime(place.anchorMinutes), formatTime(currentMin));
                }
            } else if ("food".equals(place.type) && lastFoodEndMin >= 0) {
                int minStart = lastFoodEndMin + foodGapMin;
                if (currentMin < minStart) {
                    currentMin = roundUpToTen(minStart);
                }
            }

            int dwell = DWELL_MINUTES.getOrDefault(place.type, 60);
            String startStr = formatTime(currentMin);
            int endMin = roundUpToTen(currentMin + dwell);
            String endStr = formatTime(endMin);

            ScheduleItem item = new ScheduleItem();
            item.order = place.order;
            item.name = place.name;
            item.lat = place.lat;
            item.lng = place.lng;
            item.type = place.type;
            item.time = startStr + " - " + endStr;
            item.address = place.address;
            item.link = place.link;
            item.source = place.source;
            item.distanceFromPrev = place.distanceFromPrev;
            items.add(item);

            currentMin = endMin;
            if ("food".equals(place.type)) lastFoodEndMin = currentMin;
        }

        return new Build(items, currentMin);
    }
}
