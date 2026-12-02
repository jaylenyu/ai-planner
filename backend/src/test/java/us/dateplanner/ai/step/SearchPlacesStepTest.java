package us.dateplanner.ai.step;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import us.dateplanner.ai.model.ActivityIntent;
import us.dateplanner.ai.model.IntentPayload;
import us.dateplanner.ai.model.ParsedInput;
import us.dateplanner.ai.model.PipelineContext;
import us.dateplanner.ai.model.PlaceResult;
import us.dateplanner.common.ApiException;
import us.dateplanner.places.PlacesService;

/** search-places.step.spec.ts 포팅 (4개) + 추가. */
class SearchPlacesStepTest {
    private PlacesService places;
    private SearchPlacesStep step;

    @BeforeEach
    void setUp() {
        places = mock(PlacesService.class);
        when(places.searchNearbyKakao(anyString(), anyDouble(), anyDouble(), anyInt())).thenReturn(List.of());
        step = new SearchPlacesStep(places);
    }

    private static PlaceResult place(String name, String category, String address, String source) {
        return new PlaceResult(name, 37.55, 126.93, category, address, source);
    }

    private static PipelineContext ctx(String raw, String loc, List<String> prefs, ActivityIntent... acts) {
        PipelineContext c = new PipelineContext(raw, "date");
        ParsedInput p = new ParsedInput();
        p.location = loc;
        p.activities = List.of();
        p.timeOfDay = "full-day";
        p.preferences = prefs;
        c.parsed = p;
        IntentPayload i = new IntentPayload();
        i.location = loc;
        i.searchLocation = loc;
        i.lat = 37.55;
        i.lng = 126.93;
        i.mode = "date";
        i.activities = new ArrayList<>(List.of(acts));
        i.startTime = "10:00";
        i.endTime = "20:00";
        c.intent = i;
        return c;
    }

    private static ActivityIntent act(String id, String type, String slotQuery, String naverQuery, Integer anchor, boolean locked) {
        ActivityIntent a = new ActivityIntent(id, type, slotQuery, naverQuery);
        a.anchorMinutes = anchor;
        a.orderLocked = locked ? Boolean.TRUE : null;
        a.required = true;
        return a;
    }

    private List<String> searchedQueries() {
        ArgumentCaptor<String> q = ArgumentCaptor.forClass(String.class);
        verify(places, atLeastOnce()).searchNearby(q.capture(), anyString(), anyInt());
        return q.getAllValues();
    }

    @Test
    void generic_food_slot에서는_메뉴_preference_기반_쿼리를_함께_검색한다() {
        when(places.searchNearby(anyString(), anyString(), anyInt())).thenReturn(List.of(place("테스트식당", "food", "서울", "naver")));
        PipelineContext c = ctx("연남동에서 피자먹고싶어", "연남동", List.of("피자"),
                act("slot-0", "food", "양식", "연남동 양식 레스토랑 스테이크", null, false));
        step.execute(c);

        List<String> queries = searchedQueries();
        assertTrue(queries.contains("연남동 양식 레스토랑 스테이크"));
        assertTrue(queries.contains("연남동 피자"));
        assertTrue(queries.contains("연남동 피자 맛집"));
        assertTrue(c.rawPlaces.containsKey("slot-0"));
    }

    @Test
    void food_flow에서는_slotId별로_다른_쿼리를_독립_검색한다() {
        when(places.searchNearby(anyString(), anyString(), anyInt())).thenReturn(List.of(place("테스트장소", "food", "경기 부천", "naver")));
        PipelineContext c = ctx("오늘 부천에서 맛집갔다가", "부천", List.of("이자카야"),
                act("slot-0", "food", "맛집", "부천 맛집 레스토랑", 720, true),
                act("slot-1", "cafe", "카페", "부천 카페 디저트", null, true),
                act("slot-2", "food", "이자카야", "부천 이자카야", 1080, true));
        step.execute(c);

        List<String> queries = searchedQueries();
        assertTrue(queries.contains("부천 맛집 레스토랑"));
        assertTrue(queries.contains("부천 이자카야"));
        assertEquals(1, queries.stream().filter("부천 이자카야"::equals).count());
        assertTrue(c.rawPlaces.containsKey("slot-0"));
        assertTrue(c.rawPlaces.containsKey("slot-2"));
    }

    @Test
    void 영화_슬롯에서는_영화관_체인_쿼리를_함께_검색한다() {
        when(places.searchNearby(anyString(), anyString(), anyInt())).thenReturn(List.of(place("CGV 홍대", "영화관", "서울", "naver")));
        PipelineContext c = ctx("홍대에서 영화 보고 싶어", "홍대", List.of(),
                act("slot-0", "activity", "영화", "홍대 CGV 롯데시네마 메가박스 영화관", null, false));
        step.execute(c);

        assertTrue(searchedQueries().containsAll(List.of(
                "홍대 CGV 롯데시네마 메가박스 영화관", "홍대 영화관", "홍대 CGV", "홍대 메가박스", "홍대 롯데시네마")));
        ArgumentCaptor<Integer> d = ArgumentCaptor.forClass(Integer.class);
        verify(places, atLeastOnce()).searchNearby(anyString(), anyString(), d.capture());
        assertTrue(d.getAllValues().stream().allMatch(v -> v == 8));
        ArgumentCaptor<Integer> kd = ArgumentCaptor.forClass(Integer.class);
        verify(places, atLeastOnce()).searchNearbyKakao(anyString(), anyDouble(), anyDouble(), kd.capture());
        assertTrue(kd.getAllValues().stream().allMatch(v -> v == 8));
    }

    @Test
    void Naver와_Kakao_후보를_교차_병합하고_slot_후보를_20개로_제한한다() {
        List<PlaceResult> naver = IntStream.rangeClosed(1, 12).mapToObj(i -> place("네이버" + i, "카페", "서울", "naver")).toList();
        List<PlaceResult> kakao = IntStream.rangeClosed(1, 12).mapToObj(i -> place("카카오" + i, "카페", "서울", "kakao")).toList();
        when(places.searchNearby(anyString(), anyString(), anyInt())).thenReturn(naver);
        when(places.searchNearbyKakao(anyString(), anyDouble(), anyDouble(), anyInt())).thenReturn(kakao);
        PipelineContext c = ctx("홍대 카페", "홍대", List.of(), act("slot-0", "cafe", "카페", "홍대 카페", null, false));
        step.execute(c);

        verify(places).searchNearby("홍대 카페", "cafe", 10);
        assertEquals(20, c.rawPlaces.get("slot-0").size());
        assertEquals(List.of("네이버1", "카카오1", "네이버2", "카카오2"),
                c.rawPlaces.get("slot-0").subList(0, 4).stream().map(p -> p.name).toList());
    }

    @Test
    void 모든_소스가_비면_400을_던진다() {
        when(places.searchNearby(anyString(), anyString(), anyInt())).thenReturn(List.of());
        PipelineContext c = ctx("홍대 카페", "홍대", List.of(), act("slot-0", "cafe", "카페", "홍대 카페", null, false));
        ApiException e = org.junit.jupiter.api.Assertions.assertThrows(ApiException.class, () -> step.execute(c));
        assertEquals(400, e.getStatus().value());
    }

    @Test
    void 첫_검색이_비면_타입별_폴백_쿼리로_재시도한다() {
        when(places.searchNearby(anyString(), anyString(), anyInt())).thenReturn(List.of());
        PipelineContext c = ctx("x", "홍대", List.of(), act("slot-0", "cafe", "카페", "홍대 아무거나", null, false));
        try {
            step.execute(c);
        } catch (ApiException ignored) {
        }
        assertTrue(searchedQueries().contains("홍대 카페"));
    }
}
