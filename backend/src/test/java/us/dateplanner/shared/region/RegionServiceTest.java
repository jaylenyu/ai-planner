package us.dateplanner.shared.region;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import us.dateplanner.shared.region.RegionService.ScanMatch;

/**
 * 실제 regions.json을 로드해서 실행하는 통합 스타일 단위 테스트.
 * regions.json 은 src/main/resources/regions/regions.json 을 그대로 읽는다
 * (기본값 src/main/resources/regions/regions.json, -Dregions.json.path=... 로 덮어쓰기 가능).
 */
class RegionServiceTest {
    private static RegionService service;

    @BeforeAll
    static void init() throws IOException {
        Path path = Path.of(System.getProperty(
                "regions.json.path", "src/main/resources/regions/regions.json"));
        try (InputStream in = Files.newInputStream(path)) {
            service = new RegionService(in);
        }
    }

    private static Optional<ScanMatch> landmark(String text) {
        return service.scanAll(text).stream().filter(m -> "landmark".equals(m.region().type)).findFirst();
    }

    @Nested
    @DisplayName("RegionService — scanAll / resolveBest")
    class ResolveBest {
        @Test
        @DisplayName("\"성수동 카페 투어\" → 동 해상도 성수동 반환 (성동 아님)")
        void seongsuDong() {
            assertEquals("성수동", service.resolveBest("성수동 카페 투어"));
        }

        @Test
        @DisplayName("\"강남에서 저녁\" → 강남 (sigungu)")
        void gangnam() {
            assertEquals("강남", service.resolveBest("강남에서 저녁"));
        }

        @Test
        @DisplayName("\"상주 여행\" → 상주 (sigungu)")
        void sangju() {
            assertEquals("상주", service.resolveBest("상주 여행"));
        }

        @Test
        @DisplayName("\"연남동 맛집\" → 연남동 (dong, 마포 아님)")
        void yeonnamDong() {
            assertEquals("연남동", service.resolveBest("연남동 맛집"));
        }

        @Test
        @DisplayName("\"이태원에서 술 한잔\" → 이태원")
        void itaewon() {
            assertEquals("이태원", service.resolveBest("이태원에서 술 한잔"));
        }

        @Test
        @DisplayName("\"홍대 데이트 코스\" → 홍대")
        void hongdae() {
            assertEquals("홍대", service.resolveBest("홍대 데이트 코스"));
        }

        @Test
        @DisplayName("\"해운대 바다 여행\" → 해운대")
        void haeundae() {
            assertEquals("해운대", service.resolveBest("해운대 바다 여행"));
        }

        @Test
        @DisplayName("\"제주도 여행 일정\" → 제주")
        void jeju() {
            String result = service.resolveBest("제주도 여행 일정");
            assertEquals("제주", result);
        }

        @Test
        @DisplayName("지역명 없는 입력 → null 반환")
        void noRegion() {
            assertNull(service.resolveBest("당일치기 여행 추천해줘"));
        }

        @Test
        @DisplayName("빈 문자열 → null 반환")
        void emptyString() {
            assertNull(service.resolveBest(""));
        }

        @Test
        @DisplayName("dong이 sigungu보다 우선 (\"성수동\" vs \"성동\" 동시 포함 시)")
        void dongOverSigungu() {
            String result = service.resolveBest("성수동 성동구 카페");
            assertEquals("성수동", result);
        }

        @Test
        @DisplayName("\"뚝섬역 근처\" → landmark \"뚝섬\" 반환 (landmark > dong 우선)")
        void ttukseomLandmark() {
            String result = service.resolveBest("뚝섬역 근처 카페");
            assertEquals("뚝섬", result);
        }

        @Test
        @DisplayName("\"강남역에서 저녁\" → landmark \"강남\" 반환")
        void gangnamStationLandmark() {
            String result = service.resolveBest("강남역에서 저녁");
            assertEquals("강남", result);
        }

        @Test
        @DisplayName("\"홍대입구역 데이트\" → landmark \"홍대입구\" 반환")
        void hongdaeIpguLandmark() {
            String result = service.resolveBest("홍대입구역 데이트");
            assertEquals("홍대입구", result);
        }

        @Test
        @DisplayName("\"왕십리역 근처에서 카페갔다가 맛집 가고싶어\" → landmark \"왕십리\" 반환")
        void wangsimniLandmark() {
            String result = service.resolveBest("왕십리역 근처에서 카페갔다가 맛집 가고싶어");
            assertEquals("왕십리", result);
        }

        @Test
        @DisplayName("왕십리 landmark에 좌표가 있다")
        void wangsimniHasCoords() {
            Optional<ScanMatch> match = landmark("왕십리역");
            assertTrue(match.isPresent());
            assertNotNull(match.get().region().lat);
            assertNotNull(match.get().region().lng);
        }

        @Test
        @DisplayName("왕십리 landmark에 parentRegion이 있다")
        void wangsimniParentRegion() {
            Optional<ScanMatch> match = landmark("왕십리역");
            assertTrue(match.isPresent());
            assertEquals("성동", match.get().region().parentRegion);
        }

        @Test
        @DisplayName("landmark 레코드에 좌표가 있다")
        void landmarkHasCoords() {
            Optional<ScanMatch> match = landmark("강남역");
            assertTrue(match.isPresent());
            assertNotNull(match.get().region().lat);
            assertNotNull(match.get().region().lng);
        }
    }

    @Nested
    @DisplayName("scanAll")
    class ScanAll {
        @Test
        @DisplayName("\"강남에서 저녁 데이트\"에서 강남 매칭")
        void gangnamMatch() {
            List<ScanMatch> matches = service.scanAll("강남에서 저녁 데이트");
            List<String> tokens = matches.stream().map(ScanMatch::token).toList();
            assertTrue(tokens.contains("강남"));
        }

        @Test
        @DisplayName("동일 region code는 중복 수집되지 않는다")
        void noDuplicateCodes() {
            // "성수동"과 "성수"는 같은 region code를 가질 수 있음
            List<ScanMatch> matches = service.scanAll("성수동 성수 카페");
            List<String> codes = matches.stream().map(m -> m.region().code).toList();
            assertEquals(new HashSet<>(codes).size(), codes.size());
        }

        @Test
        @DisplayName("조사가 붙은 \"상주에서\"에서 상주 추출")
        void sangjuWithParticle() {
            List<ScanMatch> matches = service.scanAll("상주에서 맛있는 여행");
            List<String> tokens = matches.stream().map(ScanMatch::token).toList();
            assertTrue(tokens.contains("상주"));
        }
    }

    @Nested
    @DisplayName("normalize (regression)")
    class Normalize {
        @Test
        @DisplayName("홍대 alias → normalize 결과 non-null")
        void hongdaeNormalize() {
            // 홍대는 CUSTOM_ALIAS_BY_FULL 등록 alias → sigungu 수준 값 반환
            assertNotNull(service.normalize("홍대"));
        }

        @Test
        @DisplayName("해운대 → normalize 결과 non-null")
        void haeundaeNormalize() {
            assertNotNull(service.normalize("해운대"));
        }

        @Test
        @DisplayName("없는 지역 → null")
        void unknownRegion() {
            assertNull(service.normalize("없는지역이름xyz"));
        }
    }
}
