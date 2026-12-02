package us.dateplanner.shared.util;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** URL/숫자 변환에서 JavaScript(encodeURIComponent, URLSearchParams, parseInt, parseFloat, String(number)) 결과를 재현. */
public final class JsCodec {
    private JsCodec() {}

    private static final Pattern PARSE_INT = Pattern.compile("^[+-]?\\d+");
    private static final Pattern PARSE_FLOAT = Pattern.compile("^[+-]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?");

    /** encodeURIComponent: A-Z a-z 0-9 - _ . ! ~ * ' ( ) 를 제외한 모든 문자를 UTF-8 퍼센트 인코딩. */
    public static String encodeURIComponent(String s) {
        String enc = URLEncoder.encode(s, StandardCharsets.UTF_8);
        return enc.replace("+", "%20")
                .replace("%21", "!")
                .replace("%27", "'")
                .replace("%28", "(")
                .replace("%29", ")")
                .replace("%7E", "~");
    }

    /** URLSearchParams 값 인코딩 (공백 → +). */
    public static String encodeFormValue(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    /** parseInt(str) — 선행 공백 허용, 숫자가 없으면 NaN. */
    public static double parseInt(String s) {
        if (s == null) return Double.NaN;
        Matcher m = PARSE_INT.matcher(JsText.trim(s));
        if (!m.find()) return Double.NaN;
        String digits = m.group();
        return new BigDecimal(digits.startsWith("+") ? digits.substring(1) : digits).doubleValue();
    }

    /** parseFloat(str) — 선행 숫자 접두부만 해석, 없으면 NaN. */
    public static double parseFloat(String s) {
        if (s == null) return Double.NaN;
        Matcher m = PARSE_FLOAT.matcher(JsText.trim(s));
        if (!m.find()) return Double.NaN;
        return Double.parseDouble(m.group());
    }

    /** String(number) — 정수값은 소수점 없이, 그 외 최단 표현. */
    public static String numberToString(double d) {
        if (Double.isNaN(d)) return "NaN";
        if (Double.isInfinite(d)) return d > 0 ? "Infinity" : "-Infinity";
        return new BigDecimal(Double.toString(d)).stripTrailingZeros().toPlainString();
    }
}
