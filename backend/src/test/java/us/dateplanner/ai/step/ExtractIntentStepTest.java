package us.dateplanner.ai.step;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import us.dateplanner.ai.model.ActivitySlot;
import us.dateplanner.ai.model.ParsedInput;
import us.dateplanner.ai.model.PipelineContext;
import us.dateplanner.ai.model.RequestedCounts;
import us.dateplanner.ai.model.SoftConstraints;
import us.dateplanner.places.PlacesService;
import us.dateplanner.places.PlacesService.LatLng;
import us.dateplanner.shared.region.AliasLearningService;
import us.dateplanner.shared.region.RegionRecord;
import us.dateplanner.shared.region.RegionService;

/** extract-intent.step.spec.ts 포팅 (5개) + 추가. */
class ExtractIntentStepTest {
    private PlacesService places;
    private RegionService region;
    private AliasLearningService alias;
    private ExtractIntentStep step;

    @BeforeEach
    void setUp() {
        places = mock(PlacesService.class);
        region = mock(RegionService.class);
        alias = mock(AliasLearningService.class);
        when(region.getRegion(anyString())).thenAnswer(inv -> {
            RegionRecord r = new RegionRecord();
            r.type = "dong";
            r.shortName = inv.getArgument(0);
            r.lat = 37.5665;
            r.lng = 126.978;
            return r;
        });
        step = new ExtractIntentStep(places, region, alias);
    }

    private static ParsedInput parsed(String location, List<String> activities, List<String> prefs) {
        ParsedInput p = new ParsedInput();
        p.location = location;
        p.activities = activities;
        p.timeOfDay = "full-day";
        p.preferences = prefs;
        return p;
    }

    private static PipelineContext ctx(String raw, String mode, ParsedInput p) {
        PipelineContext c = new PipelineContext(raw, mode);
        c.parsed = p;
        return c;
    }

    @Test
    void food_preference가_있으면_food_naverQuery에_우선_반영한다() {
        PipelineContext c = ctx("연남동에서 피자먹고싶어", "date", parsed("연남동", List.of("양식"), List.of("피자")));
        step.execute(c);
        assertEquals("연남동 피자 레스토랑", c.intent.activities.get(0).naverQuery);
        assertEquals("slot-0", c.intent.activities.get(0).slotId);
    }

    @Test
    void 해장국_같은_메뉴_선호는_그대로_food_검색어에_반영한다() {
        PipelineContext c = ctx("양평에서 해장국과 카페", "date", parsed("양평", List.of("맛집", "카페"), List.of("해장국")));
        step.execute(c);
        assertEquals("양평 해장국", c.intent.activities.get(0).naverQuery);
    }

    private static ActivitySlot slot(String id, String keyword, String type, String query, Integer anchor) {
        ActivitySlot s = new ActivitySlot();
        s.slotId = id;
        s.keyword = keyword;
        s.type = type;
        s.slotQuery = query;
        s.anchorMinutes = anchor;
        s.orderLocked = true;
        s.required = true;
        return s;
    }

    @Test
    void flow가_있으면_slotQuery별로_점심_저녁_food를_분리한다() {
        ParsedInput p = parsed("부천", List.of("맛집", "카페", "저녁", "산책"), List.of("이자카야"));
        p.flow = List.of(
                slot("slot-0", "맛집", "food", "맛집", 720),
                slot("slot-1", "카페", "cafe", "카페", null),
                slot("slot-2", "이자카야", "food", "이자카야", 1080));
        PipelineContext c = ctx("오늘 부천에서 맛집갔다가 이쁜 카페가고싶어. 저녁은 이자카야를 가고싶고, 저녁먹고 근처 산책했으면 좋겠어", "date", p);
        step.execute(c);

        assertEquals(List.of("slot-0", "slot-1", "slot-2"), c.intent.activities.stream().map(a -> a.slotId).toList());
        assertEquals("부천 맛집 레스토랑", c.intent.activities.get(0).naverQuery);
        assertEquals("부천 이자카야", c.intent.activities.get(2).naverQuery);
        assertTrue(c.intent.activities.stream().allMatch(a -> Boolean.TRUE.equals(a.orderLocked)));
    }

    @Test
    void 영화_활동은_subtype_movie로_정규화한다() {
        PipelineContext c = ctx("홍대에서 영화 보고 싶어", "date", parsed("홍대", List.of("영화"), List.of()));
        step.execute(c);
        assertEquals("activity", c.intent.activities.get(0).type);
        assertEquals("movie", c.intent.activities.get(0).subtype);
        assertTrue(c.intent.activities.get(0).naverQuery.contains("영화관"));
    }

    @Test
    void anchorArea가_있으면_location은_유지하고_searchLocation만_바꾼다() {
        when(places.geocodeCity("서울")).thenReturn(new LatLng(37.5665, 126.978));
        when(places.geocodeCity("해운대")).thenReturn(new LatLng(35.1587, 129.1604));
        when(region.getRegion(anyString())).thenAnswer(inv -> {
            if (!"서울".equals(inv.getArgument(0))) return null;
            RegionRecord r = new RegionRecord();
            r.type = "city";
            r.shortName = "서울";
            return r;
        });

        ParsedInput p = parsed("서울", List.of("맛집", "카페"), List.of());
        p.softConstraints = new SoftConstraints();
        p.softConstraints.anchorArea = "해운대";
        p.softConstraints.compactRoute = true;
        PipelineContext c = ctx("부산에서 하루 여행인데 해운대 근처로만 동선 최소화해서 짜줘", "trip", p);
        step.execute(c);

        assertEquals("서울", c.intent.location);
        assertEquals("해운대", c.intent.searchLocation);
        assertEquals(35.1587, c.intent.lat);
    }

    // ---- 추가 ----

    @Test
    void requestedCounts는_등장_순서대로_슬롯을_추가한다() {
        ParsedInput p = parsed("홍대", List.of("영화"), List.of());
        RequestedCounts rc = new RequestedCounts();
        rc.set("cafe", 1);
        rc.set("food", 1);
        p.requestedCounts = rc;
        PipelineContext c = ctx("홍대 영화", "date", p);
        step.execute(c);
        // 영화(activity) 뒤에 cafe, food 순으로 추가 후 date 모드 정렬(food, activity, cafe)
        assertEquals(List.of("food", "activity", "cafe"), c.intent.activities.stream().map(a -> a.type).toList());
        assertEquals("slot-2", c.intent.activities.get(0).slotId); // cafe=slot-1, food=slot-2
    }

    @Test
    void 좌표_해석이_모두_실패하면_서울로_fallback하고_alias_학습은_하지_않는다() {
        when(region.getRegion(anyString())).thenReturn(null);
        when(places.geocodeCity(anyString())).thenReturn(null);
        ParsedInput p = parsed("용리단길", List.of("맛집", "카페"), new ArrayList<>());
        PipelineContext c = ctx("용리단길 맛집", "date", p);
        c.unrecognizedLocationToken = "용리단길";
        step.execute(c);
        assertEquals("서울", c.intent.location);
        assertEquals(37.5665, c.intent.lat);
        org.mockito.Mockito.verifyNoInteractions(alias);
    }
}
