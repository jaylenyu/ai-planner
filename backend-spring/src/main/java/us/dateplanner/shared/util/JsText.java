package us.dateplanner.shared.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.regex.Pattern;

/** JavaScript 문자열/숫자 의미론을 그대로 재현하는 헬퍼 (원본과 동일한 결과를 내기 위함). */
public final class JsText {
    private JsText() {}

    /** JS 정규식 \s 와 동일한 문자 집합 (WhiteSpace + LineTerminator). 문자 클래스 본문. */
    public static final String JS_WS_CLASS =
            "\\t\\n\\u000B\\f\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF";

    private static final Pattern WS_RUN = Pattern.compile("[" + JS_WS_CLASS + "]+");

    /** value.replace(/\s+/g, '') */
    public static String removeWhitespace(String value) {
        return WS_RUN.matcher(value).replaceAll("");
    }

    /** value.replace(/\s+/g, '').toLowerCase() */
    public static String squashLower(String value) {
        return removeWhitespace(value).toLowerCase(Locale.ROOT);
    }

    /** String.prototype.trim() */
    public static String trim(String s) {
        int start = 0;
        int end = s.length();
        while (start < end && isJsWhitespace(s.charAt(start))) start++;
        while (end > start && isJsWhitespace(s.charAt(end - 1))) end--;
        return s.substring(start, end);
    }

    private static boolean isJsWhitespace(char c) {
        return (c >= 0x09 && c <= 0x0D)
                || c == ' '
                || c == 0xA0
                || c == 0x1680
                || (c >= 0x2000 && c <= 0x200A)
                || c == 0x2028
                || c == 0x2029
                || c == 0x202F
                || c == 0x205F
                || c == 0x3000
                || c == 0xFEFF;
    }

    /** Number.prototype.toFixed(digits) — 정확한 십진 전개 기준 반올림(tie는 큰 쪽). */
    public static String toFixed(double x, int digits) {
        if (Double.isNaN(x)) return "NaN";
        if (Double.isInfinite(x)) return x > 0 ? "Infinity" : "-Infinity";
        boolean negative = x < 0;
        BigDecimal v = new BigDecimal(Math.abs(x)).setScale(digits, RoundingMode.HALF_UP);
        return (negative ? "-" : "") + v.toPlainString();
    }
}
