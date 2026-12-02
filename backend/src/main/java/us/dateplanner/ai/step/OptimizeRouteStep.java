package us.dateplanner.ai.step;

import static us.dateplanner.ai.util.PlaceDiversityUtil.normalizePlaceKey;
import static us.dateplanner.shared.util.Haversine.haversine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import us.dateplanner.ai.model.ActivityIntent;
import us.dateplanner.ai.model.IntentPayload;
import us.dateplanner.ai.model.OrderedPlace;
import us.dateplanner.ai.model.PipelineContext;
import us.dateplanner.ai.model.PlaceResult;
import us.dateplanner.shared.util.JsText;

/**
 * optimize-route.step.ts 포팅. 원본은 인스턴스 필드(distanceMemo)에 실행 상태를 두었으나,
 * 여기서는 실행마다 새로 만드는 {@link Run} 로 옮겨 동시 요청에서도 안전하다.
 */
public class OptimizeRouteStep {
    private static final Logger log = LoggerFactory.getLogger(OptimizeRouteStep.class);

    private static final int BEAM_WIDTH = 64;
    private static final int DUPLICATE_PLACE_PENALTY = 4;

    /** RoutePlace = OrderedPlace 중 order/distanceFromPrev/travelMinutes 를 아직 채우지 않은 것 */
    private record CandidateGroup(String slotId, List<OrderedPlace> places) {}

    private record BeamState(List<OrderedPlace> places, Set<String> keys, double score) {}

    private record EvaluatedRoute(List<OrderedPlace> route, double distance, double finalScore) {}

    private static int roundUpToTen(double minutes) {
        return (int) (Math.ceil(minutes / 10) * 10);
    }

    private static int sign(double d) {
        return d > 0 ? 1 : d < 0 ? -1 : 0;
    }

    public void execute(PipelineContext ctx) {
        new Run().execute(ctx);
    }

    private static final class Run {
        private final Map<String, Double> distanceMemo = new HashMap<>();

        void execute(PipelineContext ctx) {
            IntentPayload intent = ctx.intent;
            Map<String, List<PlaceResult>> candidates = ctx.candidates;

            List<CandidateGroup> groups = new ArrayList<>();
            for (ActivityIntent activity : intent.activities) {
                List<PlaceResult> list = candidates.get(activity.slotId);
                if (list == null) list = List.of();
                List<OrderedPlace> places = new ArrayList<>();
                for (PlaceResult place : list) {
                    OrderedPlace copy = new OrderedPlace(place);
                    copy.slotId = activity.slotId;
                    copy.type = activity.type;
                    copy.anchorMinutes = activity.anchorMinutes;
                    copy.required = activity.required;
                    places.add(copy);
                }
                if (!places.isEmpty()) groups.add(new CandidateGroup(activity.slotId, places));
            }

            double distancePenaltyDivisor = "date".equals(intent.mode) ? 2.5 : 4;
            List<List<OrderedPlace>> combinations =
                    buildCandidateCombinations(groups, intent.lat, intent.lng, distancePenaltyDivisor);
            if (combinations.isEmpty()) {
                ctx.orderedPlaces = new ArrayList<>();
                return;
            }

            boolean locked = false;
            for (ActivityIntent a : intent.activities) {
                if (Boolean.TRUE.equals(a.orderLocked)) {
                    locked = true;
                    break;
                }
            }
            double selectionRoll = ctx.rand();
            List<EvaluatedRoute> ranked = new ArrayList<>();
            for (List<OrderedPlace> sequence : combinations) {
                List<OrderedPlace> route = locked
                        ? makeOrdered(sequence, intent.lat, intent.lng)
                        : optimizeSequence(sequence, intent.lat, intent.lng);
                double distance = totalDistance(route, intent.lat, intent.lng);
                double candidateScore = 0;
                for (OrderedPlace place : sequence) {
                    candidateScore = candidateScore + (place.score != null ? place.score : 0);
                }
                ranked.add(new EvaluatedRoute(
                        route,
                        distance,
                        candidateScore - duplicatePlacePenalty(sequence) - distance / distancePenaltyDivisor));
            }
            ranked.sort((a, b) -> {
                int s = sign(b.finalScore() - a.finalScore());
                return s != 0 ? s : sign(a.distance() - b.distance());
            });

            EvaluatedRoute winner = pickWeightedTopRoute(ranked, selectionRoll);
            ctx.orderedPlaces = winner.route();

            StringBuilder routeNames = new StringBuilder();
            for (int i = 0; i < winner.route().size(); i++) {
                if (i > 0) routeNames.append(" → ");
                routeNames.append(winner.route().get(i).name);
            }
            log.info("{} 최적화 완료: {} (distance {}km, score {})",
                    locked ? "흐름 후보 조합" : "경로 후보 조합", routeNames,
                    JsText.toFixed(winner.distance(), 2), JsText.toFixed(winner.finalScore(), 2));
        }

        private List<List<OrderedPlace>> buildCandidateCombinations(
                List<CandidateGroup> groups, double startLat, double startLng, double distancePenaltyDivisor) {
            List<BeamState> beams = new ArrayList<>();
            beams.add(new BeamState(new ArrayList<>(), new LinkedHashSet<>(), 0));

            for (CandidateGroup group : groups) {
                List<BeamState> next = new ArrayList<>();
                for (BeamState beam : beams) {
                    boolean addedUniqueCandidate = false;

                    for (OrderedPlace place : group.places()) {
                        String key = normalizePlaceKey(place.name);
                        if (beam.keys().contains(key)) continue;
                        addedUniqueCandidate = true;
                        next.add(extend(beam, place, 0, startLat, startLng, distancePenaltyDivisor));
                    }

                    if (!addedUniqueCandidate && !beam.places().isEmpty()) {
                        for (OrderedPlace place : group.places()) {
                            next.add(extend(beam, place, DUPLICATE_PLACE_PENALTY, startLat, startLng,
                                    distancePenaltyDivisor));
                        }
                    }
                }

                next.sort((a, b) -> sign(b.score() - a.score()));
                beams = next.size() > BEAM_WIDTH ? new ArrayList<>(next.subList(0, BEAM_WIDTH)) : next;
                if (beams.isEmpty()) break;
            }

            List<List<OrderedPlace>> result = new ArrayList<>();
            for (BeamState beam : beams) {
                if (!beam.places().isEmpty()) result.add(beam.places());
            }
            return result;
        }

        /** pushCandidate: 빔에 장소 하나를 덧붙인 새 상태 */
        private BeamState extend(
                BeamState beam, OrderedPlace place, double duplicatePenalty,
                double startLat, double startLng, double distancePenaltyDivisor) {
            String key = normalizePlaceKey(place.name);
            OrderedPlace prev = beam.places().isEmpty() ? null : beam.places().get(beam.places().size() - 1);
            double prevLat = prev != null ? prev.lat : startLat;
            double prevLng = prev != null ? prev.lng : startLng;
            double distancePenalty = distance(prevLat, prevLng, place.lat, place.lng) / distancePenaltyDivisor;
            List<OrderedPlace> places = new ArrayList<>(beam.places());
            places.add(place);
            Set<String> keys = new LinkedHashSet<>(beam.keys());
            keys.add(key);
            return new BeamState(
                    places,
                    keys,
                    beam.score() + (place.score != null ? place.score : 0) - distancePenalty - duplicatePenalty);
        }

        private double duplicatePlacePenalty(List<OrderedPlace> places) {
            Set<String> seen = new HashSet<>();
            int duplicateCount = 0;
            for (OrderedPlace place : places) {
                String key = normalizePlaceKey(place.name);
                if (!seen.add(key)) duplicateCount += 1;
            }
            return duplicateCount * DUPLICATE_PLACE_PENALTY;
        }

        private EvaluatedRoute pickWeightedTopRoute(List<EvaluatedRoute> ranked, double selectionRoll) {
            if (ranked.isEmpty()) return new EvaluatedRoute(new ArrayList<>(), 0, 0);
            if (ranked.size() == 1) return ranked.get(0);

            double bestScore = ranked.get(0).finalScore();
            List<EvaluatedRoute> top = new ArrayList<>();
            for (int index = 0; index < ranked.size(); index++) {
                EvaluatedRoute entry = ranked.get(index);
                if (index < 5 || bestScore - entry.finalScore() <= 0.75) top.add(entry);
            }
            double[] weights = new double[top.size()];
            double totalWeight = 0;
            for (int i = 0; i < top.size(); i++) {
                weights[i] = Math.max(0.05, 1 + top.get(i).finalScore() - (bestScore - 0.75));
                totalWeight = totalWeight + weights[i];
            }
            double cursor = selectionRoll * totalWeight;

            for (int i = 0; i < top.size(); i++) {
                cursor -= weights[i];
                if (cursor <= 0) return top.get(i);
            }

            return top.get(top.size() - 1);
        }

        private List<OrderedPlace> optimizeSequence(List<OrderedPlace> places, double startLat, double startLng) {
            return twoOpt(nearestNeighbor(places, startLat, startLng), startLat, startLng);
        }

        private List<OrderedPlace> nearestNeighbor(List<OrderedPlace> places, double startLat, double startLng) {
            List<OrderedPlace> unvisited = new ArrayList<>(places);
            List<OrderedPlace> ordered = new ArrayList<>();
            double currentLat = startLat;
            double currentLng = startLng;

            while (!unvisited.isEmpty()) {
                double minDist = Double.POSITIVE_INFINITY;
                int minIdx = 0;
                for (int i = 0; i < unvisited.size(); i++) {
                    OrderedPlace p = unvisited.get(i);
                    double d = distance(currentLat, currentLng, p.lat, p.lng);
                    if (d < minDist) {
                        minDist = d;
                        minIdx = i;
                    }
                }
                OrderedPlace next = unvisited.remove(minIdx);
                OrderedPlace copy = new OrderedPlace(next);
                copy.order = ordered.size() + 1;
                copy.distanceFromPrev = minDist;
                copy.travelMinutes = roundUpToTen(Math.ceil((minDist / 5) * 60));
                ordered.add(copy);
                currentLat = next.lat;
                currentLng = next.lng;
            }
            return ordered;
        }

        private List<OrderedPlace> makeOrdered(List<OrderedPlace> sequence, double startLat, double startLng) {
            double prevLat = startLat;
            double prevLng = startLng;
            List<OrderedPlace> result = new ArrayList<>();
            for (int idx = 0; idx < sequence.size(); idx++) {
                OrderedPlace place = sequence.get(idx);
                double dist = distance(prevLat, prevLng, place.lat, place.lng);
                prevLat = place.lat;
                prevLng = place.lng;
                OrderedPlace copy = new OrderedPlace(place);
                copy.order = idx + 1;
                copy.distanceFromPrev = dist;
                copy.travelMinutes = roundUpToTen(Math.ceil((dist / 5) * 60));
                result.add(copy);
            }
            return result;
        }

        private double totalDistance(List<OrderedPlace> places, double startLat, double startLng) {
            if (places.isEmpty()) return 0;
            double distance = distance(startLat, startLng, places.get(0).lat, places.get(0).lng);
            for (int i = 0; i < places.size() - 1; i += 1) {
                distance += distance(places.get(i).lat, places.get(i).lng, places.get(i + 1).lat, places.get(i + 1).lng);
            }
            return distance;
        }

        private List<OrderedPlace> twoOpt(List<OrderedPlace> places, double startLat, double startLng) {
            if (places.size() < 3) return places;
            List<OrderedPlace> best = new ArrayList<>(places);
            double bestDistance = totalDistance(best, startLat, startLng);
            boolean improved = true;

            while (improved) {
                improved = false;
                for (int i = 0; i < best.size() - 1; i += 1) {
                    for (int k = i + 1; k < best.size(); k += 1) {
                        List<OrderedPlace> newRoute = twoOptSwap(best, i, k);
                        double newDistance = totalDistance(newRoute, startLat, startLng);
                        if (newDistance < bestDistance) {
                            best = newRoute;
                            bestDistance = newDistance;
                            improved = true;
                        }
                    }
                }
            }

            return makeOrdered(best, startLat, startLng);
        }

        private List<OrderedPlace> twoOptSwap(List<OrderedPlace> route, int i, int k) {
            List<OrderedPlace> result = new ArrayList<>(route.subList(0, i));
            List<OrderedPlace> middle = new ArrayList<>(route.subList(i, k + 1));
            java.util.Collections.reverse(middle);
            result.addAll(middle);
            result.addAll(route.subList(k + 1, route.size()));
            return result;
        }

        private double distance(double lat1, double lng1, double lat2, double lng2) {
            String a = fmt(lat1) + "," + fmt(lng1);
            String b = fmt(lat2) + "," + fmt(lng2);
            String key = a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a;
            Double cached = distanceMemo.get(key);
            if (cached != null) return cached;
            double value = haversine(lat1, lng1, lat2, lng2);
            distanceMemo.put(key, value);
            return value;
        }

        private static String fmt(double v) {
            return JsText.toFixed(v, 6);
        }
    }
}
