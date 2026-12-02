package us.dateplanner.shared.region;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 스트리밍 로더(문자열 합치기)가 기존 전체 매핑 로더와 같은 결과를 내는지 확인하는 회귀 테스트. */
class RegionServiceLoadTest {

    private static RegionService load(String json) {
        return new RegionService(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    private static final String JSON = """
            {"version": 3, "meta": {"nested": [1, 2, {"x": 1}]},
             "regions": [
              {"code":"1","name":"서울특별시","shortName":"서울","type":"sido","sido":"서울특별시","sigungu":null,"dong":null,
               "aliases":["서울","서울특별시"],"unknownField":"ignored"},
              {"code":"2","name":"서울특별시 종로구","shortName":"종로","type":"sigungu","sido":"서울특별시","sigungu":"종로구","dong":null,
               "aliases":["서울","종로","종로구"]},
              {"code":"LM-1","name":"삼전역","shortName":"삼전","type":"landmark","aliases":["삼전","삼전역"],
               "lat":37.5,"lng":127.08,"parentRegion":"송파","address":"서울 송파구 삼전동"}
             ],
             "trailing": "x"}
            """;

    @Test
    @DisplayName("regions 외 최상위 필드와 알 수 없는 필드는 무시하고 모든 레코드를 로드")
    void loadsRecordsAndIgnoresUnknown() {
        RegionService s = load(JSON);
        assertEquals("종로", s.normalize("종로구"));
        assertEquals("서울", s.normalize("서울특별시"));
        RegionRecord lm = s.getRegion("삼전역");
        assertNotNull(lm);
        assertEquals("landmark", lm.type);
        assertEquals(37.5, lm.lat);
        assertEquals("송파", lm.parentRegion);
        assertNull(s.getRegion("없음"));
    }

    @Test
    @DisplayName("반복 문자열은 하나의 인스턴스로 합쳐진다 (힙 절감) — 값은 동일")
    void internsRepeatedStrings() {
        RegionService s = load(JSON);
        RegionRecord seoul = s.getRegion("서울특별시"); // aliasMap: 마지막 put 이 이김(종로 레코드가 아닌 서울 레코드)
        RegionRecord jongno = s.getRegion("종로구");
        assertSame(seoul.sido, jongno.sido);
        assertSame(seoul.aliases.get(0), jongno.aliases.get(0));
        assertEquals(java.util.List.of("서울", "종로", "종로구"), jongno.aliases);
    }

    @Test
    @DisplayName("regions 배열이 없으면 UncheckedIOException")
    void missingRegionsFails() {
        assertThrows(UncheckedIOException.class, () -> load("{\"other\": []}"));
    }
}
