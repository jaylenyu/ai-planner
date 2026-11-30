package us.dateplanner.places;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import us.dateplanner.ai.model.PlaceResult;
import us.dateplanner.places.PlacesService.LatLng;
import us.dateplanner.shared.redis.RedisService;

class PlacesServiceTest {
    private static final String NAVER_HOME =
            "https://openapi.naver.com/v1/search/local.json?query=%ED%99%8D%EB%8C%80%20%EC%B9%B4%ED%8E%98&display=5&sort=comment";

    private MockRestServiceServer server;
    private RedisService redis;
    private List<Long> sleeps;
    private PlacesService service;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        redis = mock(RedisService.class);
        sleeps = new ArrayList<>();
        service = new PlacesService("id", "secret", "kakao-key", redis, builder.build(), sleeps::add);
    }

    private static final String NAVER_BODY = "{\"items\":[{\"title\":\"<b>홍대</b> 카페\",\"link\":\"http://x\","
            + "\"category\":\"카페\",\"address\":\"지번\",\"roadAddress\":\"\",\"mapx\":\"1269230000\",\"mapy\":\"375550000\"}]}";

    @Test
    void naver_결과를_변환한다_태그제거_좌표_주소폴백() {
        server.expect(requestTo(NAVER_HOME))
                .andExpect(header("X-Naver-Client-Id", "id"))
                .andExpect(header("X-Naver-Client-Secret", "secret"))
                .andRespond(withSuccess(NAVER_BODY, MediaType.APPLICATION_JSON));

        List<PlaceResult> r = service.searchNearby("홍대 카페", "cafe", 5);

        assertEquals(1, r.size());
        assertEquals("홍대 카페", r.get(0).name);
        assertEquals(37.555, r.get(0).lat, 1e-9);
        assertEquals(126.923, r.get(0).lng, 1e-9);
        assertEquals("지번", r.get(0).address);
        assertEquals("naver", r.get(0).source);
        server.verify();
    }

    @Test
    void 두번째_호출은_Redis_L2_히트면_HTTP를_호출하지_않는다() {
        when(redis.isEnabled()).thenReturn(true);
        PlaceResult p = new PlaceResult("캐시", 1, 2, "c", "a", "naver");
        when(redis.getJson("places:cafe:홍대 카페:5", PlaceResult[].class)).thenReturn(Optional.of(new PlaceResult[] {p}));

        List<PlaceResult> r = service.searchNearby("홍대 카페", "cafe", 5);

        assertEquals("캐시", r.get(0).name);
        server.verify(); // 기대 요청 0건
    }

    @Test
    void 성공하면_Redis에_1시간_TTL로_저장한다() {
        when(redis.isEnabled()).thenReturn(true);
        when(redis.getJson(anyString(), any())).thenReturn(Optional.empty());
        server.expect(requestTo(NAVER_HOME)).andRespond(withSuccess(NAVER_BODY, MediaType.APPLICATION_JSON));

        service.searchNearby("홍대 카페", "cafe", 5);

        verify(redis).setJson(eq("places:cafe:홍대 카페:5"), any(), eq(Duration.ofHours(1)));
    }

    @Test
    void 키가_없으면_빈_결과() {
        PlacesService noKey = new PlacesService("", "", "", redis, RestClient.create(), sleeps::add);
        assertTrue(noKey.searchNearby("a", "food", 5).isEmpty());
        assertTrue(noKey.searchNearbyKakao("a", 1, 2, 5).isEmpty());
        assertNull(noKey.geocodeCity("부산"));
    }

    @Test
    void http429면_지터_백오프_후_재시도하고_이후_성공한다() {
        server.expect(requestTo(NAVER_HOME)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo(NAVER_HOME)).andRespond(withSuccess(NAVER_BODY, MediaType.APPLICATION_JSON));

        List<PlaceResult> r = service.searchNearby("홍대 카페", "cafe", 5);

        assertEquals(1, r.size());
        assertEquals(1, sleeps.size());
        assertTrue(sleeps.get(0) >= 150 && sleeps.get(0) <= 450, "300*1*(rand+0.5)");
        server.verify();
    }

    @Test
    void http429가_3회_연속이면_빈_결과() {
        for (int i = 0; i < 3; i++) server.expect(requestTo(NAVER_HOME)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        assertTrue(service.searchNearby("홍대 카페", "cafe", 5).isEmpty());
        assertEquals(3, sleeps.size());
        server.verify();
    }

    @Test
    void 비_429_오류는_즉시_빈_결과() {
        server.expect(requestTo(NAVER_HOME)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        assertTrue(service.searchNearby("홍대 카페", "cafe", 5).isEmpty());
        assertTrue(sleeps.isEmpty());
    }

    @Test
    void 깨진_JSON은_500ms_대기_후_재시도한다() {
        server.expect(requestTo(NAVER_HOME)).andRespond(withSuccess("not-json", MediaType.APPLICATION_JSON));
        server.expect(requestTo(NAVER_HOME)).andRespond(withSuccess(NAVER_BODY, MediaType.APPLICATION_JSON));
        assertEquals(1, service.searchNearby("홍대 카페", "cafe", 5).size());
        assertEquals(List.of(500L), sleeps);
    }

    @Test
    void kakao_결과_변환과_요청_파라미터() {
        String url = "https://dapi.kakao.com/v2/local/search/keyword.json?query=%ED%99%8D%EB%8C%80+%EC%B9%B4%ED%8E%98"
                + "&x=126.93&y=37.55&radius=5000&size=5";
        server.expect(requestTo(url))
                .andExpect(header("Authorization", "KakaoAK kakao-key"))
                .andRespond(withSuccess(
                        "{\"documents\":[{\"place_name\":\"K카페\",\"x\":\"126.9\",\"y\":\"37.5\",\"category_name\":\"카페\","
                                + "\"address_name\":\"지번\",\"road_address_name\":\"도로명\",\"place_url\":\"http://k\"}]}",
                        MediaType.APPLICATION_JSON));

        List<PlaceResult> r = service.searchNearbyKakao("홍대 카페", 37.55, 126.93, 5);

        assertEquals("K카페", r.get(0).name);
        assertEquals(37.5, r.get(0).lat);
        assertEquals("도로명", r.get(0).address);
        assertEquals("kakao", r.get(0).source);
        server.verify();
    }

    @Test
    void kakao_캐시키_형식() {
        when(redis.isEnabled()).thenReturn(true);
        when(redis.getJson(anyString(), any())).thenReturn(Optional.empty());
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://dapi.kakao.com/")))
                .andRespond(withSuccess("{\"documents\":[]}", MediaType.APPLICATION_JSON));
        service.searchNearbyKakao("홍대 카페", 37.55, 126.93, 5);
        verify(redis).getJson("kakao:홍대 카페:37.5500:126.9300:5", PlaceResult[].class);
        // 빈 결과도 캐시 (원본 동작)
        verify(redis).setJson(eq("kakao:홍대 카페:37.5500:126.9300:5"), any(), eq(Duration.ofHours(1)));
    }

    @Test
    void geocodeCity는_시청부터_순차_시도하고_geo를_7일_캐시한다() {
        when(redis.isEnabled()).thenReturn(true);
        when(redis.getJson(anyString(), any())).thenReturn(Optional.empty());
        String base = "https://openapi.naver.com/v1/search/local.json?query=";
        server.expect(requestTo(base + "%EC%A0%9C%EC%A3%BC%EC%8B%9C%EC%B2%AD&display=1&sort=comment"))
                .andRespond(withSuccess("{\"items\":[]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(base + "%EC%A0%9C%EC%A3%BC%EA%B5%B0%EC%B2%AD&display=1&sort=comment"))
                .andRespond(withSuccess(NAVER_BODY, MediaType.APPLICATION_JSON));

        LatLng r = service.geocodeCity("제주");

        assertNotNull(r);
        assertEquals(37.555, r.lat(), 1e-9);
        verify(redis).setJson(eq("geo:제주군청"), any(), eq(Duration.ofDays(7)));
        server.verify();
    }

    @Test
    void http401이면_geocodeCity는_이후_호출을_중단한다() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://openapi.naver.com/")))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertNull(service.geocodeCity("제주"));
        assertNull(service.geocodeCity("부산")); // 플래그로 즉시 null — 추가 HTTP 없음
        server.verify();
        verify(redis, never()).setJson(anyString(), any(), any());
    }
}
