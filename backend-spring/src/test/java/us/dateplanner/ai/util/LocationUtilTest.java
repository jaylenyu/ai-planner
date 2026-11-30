package us.dateplanner.ai.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static us.dateplanner.ai.util.LocationUtil.normalizeLocation;
import static us.dateplanner.ai.util.LocationUtil.stripLocationParticles;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class LocationUtilTest {

    @Nested
    @DisplayName("normalizeLocation — 파싱된 지명 정규화")
    class NormalizeLocation {
        @Test
        @DisplayName("따옴표·공백만 제거, 조사 제거 없음")
        void removesQuotesAndWhitespaceOnly() {
            assertEquals("서울", normalizeLocation("서울"));
            assertEquals("부산", normalizeLocation("\"부산\""));
            assertEquals("강릉", normalizeLocation("  강릉  "));
        }

        @Test
        @DisplayName("빈 값은 서울 반환")
        void emptyReturnsSeoul() {
            assertEquals("서울", normalizeLocation(""));
            assertEquals("서울", normalizeLocation("  "));
        }

        @Test
        @DisplayName("조사가 붙어 있어도 지명을 자르지 않음 (LLM이 이미 제거)")
        void doesNotCutNamesEndingLikeParticles() {
            // extract-intent 입력은 LLM이 파싱한 결과이므로 "에서" 등이 오더라도
            // 지명 일부를 잘라내지 않는다.
            assertEquals("청도", normalizeLocation("청도"));
            assertEquals("전라도", normalizeLocation("전라도"));
            assertEquals("경기도", normalizeLocation("경기도"));
        }

        @Test
        @DisplayName("\"도\"/\"은\"/\"이\"/\"가\" 로 끝나는 지명 보호")
        void protectsNamesEndingInDoEunIGa() {
            assertEquals("청도", normalizeLocation("청도"));
            assertEquals("완도", normalizeLocation("완도"));
            assertEquals("진도", normalizeLocation("진도"));
            assertEquals("거제도", normalizeLocation("거제도"));
            assertEquals("울릉도", normalizeLocation("울릉도"));
            assertEquals("전라도", normalizeLocation("전라도"));
            assertEquals("경상도", normalizeLocation("경상도"));
            assertEquals("보은", normalizeLocation("보은"));
            assertEquals("삼가", normalizeLocation("삼가"));
        }
    }

    @Nested
    @DisplayName("stripLocationParticles — 날 텍스트 조사 제거")
    class StripLocationParticles {
        @Test
        @DisplayName("위치격 조사 제거")
        void stripsLocativeParticles() {
            assertEquals("상주", stripLocationParticles("상주에서"));
            assertEquals("당진", stripLocationParticles("당진에"));
            assertEquals("부산", stripLocationParticles("부산으로"));
            assertEquals("서울", stripLocationParticles("서울로"));
            assertEquals("청주", stripLocationParticles("청주부터"));
            assertEquals("인천", stripLocationParticles("인천까지"));
        }

        @Test
        @DisplayName("겹조사·구두점 제거")
        void stripsStackedParticlesAndPunctuation() {
            assertEquals("상주", stripLocationParticles("상주에서요"));
            assertEquals("문경", stripLocationParticles("문경에서요?!"));
            assertEquals("강릉", stripLocationParticles("강릉쯤"));
            assertEquals("수원", stripLocationParticles("수원근처"));
        }

        @Test
        @DisplayName("\"도\"/\"은\" 포함 지명은 에서 붙은 형태에서도 올바르게 처리")
        void handlesNamesWithDoEunBeforeEseo() {
            assertEquals("청도", stripLocationParticles("청도에서"));
            assertEquals("전라도", stripLocationParticles("전라도에서"));
            assertEquals("보은", stripLocationParticles("보은에서"));
            assertEquals("삼가", stripLocationParticles("삼가에서"));
        }
    }
}
