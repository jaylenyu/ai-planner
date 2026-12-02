package us.dateplanner.shared.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class JsCodecTest {
    @Test
    void encodeURIComponent는_JS와_동일하다() {
        assertEquals("%ED%99%8D%EB%8C%80%20%EC%B9%B4%ED%8E%98", JsCodec.encodeURIComponent("홍대 카페"));
        assertEquals("a!'()*~-_.", JsCodec.encodeURIComponent("a!'()*~-_."));
        assertEquals("%26%3D%2B%2F", JsCodec.encodeURIComponent("&=+/"));
    }

    @Test
    void parseInt_parseFloat() {
        assertEquals(375550000d, JsCodec.parseInt("375550000"));
        assertEquals(12d, JsCodec.parseInt(" 12abc"));
        assertTrue(Double.isNaN(JsCodec.parseInt("abc")));
        assertTrue(Double.isNaN(JsCodec.parseInt(null)));
        assertEquals(37.5, JsCodec.parseFloat("37.5xyz"));
        assertTrue(Double.isNaN(JsCodec.parseFloat("")));
    }

    @Test
    void numberToString은_정수에_소수점을_붙이지_않는다() {
        assertEquals("126", JsCodec.numberToString(126.0));
        assertEquals("126.978", JsCodec.numberToString(126.978));
        assertEquals("0.00001", JsCodec.numberToString(0.00001));
    }
}
