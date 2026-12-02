package us.dateplanner.admin;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;
import us.dateplanner.config.AppProperties;

/**
 * Masks admin API responses served to the public demo account (read-only ADMIN). Operates on the generic JSON tree
 * (Map / List / scalars) of a response, so every /api/admin/** endpoint is covered in one place and a new field
 * is masked by its name or by the patterns in its string value without touching AdminService.
 *
 * <ul>
 *   <li>dropped keys: paymentKey, rawResponse, ipAddress, customerKey, password and secret-like keys</li>
 *   <li>id keys (id, userId, orderId, ...): replaced by a stable HMAC pseudonym (same input, same output)</li>
 *   <li>provider ids: "[masked]" when present, so the UI can still tell which provider a user signed up with</li>
 *   <li>email: {@code a***@d***.com}; nickname and workspace name: first character + "***"; rawInput truncated</li>
 *   <li>every string: emails, JWT/Bearer/secret key=value pairs, long opaque tokens, IPv4 and order ids masked</li>
 * </ul>
 */
@Component
public class DemoMasker {

    static final String REDACTED = "[masked]";

    private static final Set<String> DROP_KEYS = Set.of("paymentkey", "rawresponse", "ipaddress", "ip", "customerkey",
            "password", "token", "secret", "accesstoken", "refreshtoken", "verifytoken", "authorization");
    private static final Set<String> ID_KEYS = Set.of("id", "userid", "ownerid", "subscriptionid", "workspaceid",
            "planid", "inviterid", "authorid", "categoryid", "orderid");
    private static final Set<String> PROVIDER_KEYS = Set.of("googleid", "kakaoid", "naverid", "providerid");

    private static final Pattern EMAIL =
            Pattern.compile("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9\\-]+(?:\\.[A-Za-z0-9\\-]+)*\\.[A-Za-z]{2,}");
    private static final Pattern JWT = Pattern.compile("eyJ[A-Za-z0-9_\\-]+\\.[A-Za-z0-9_\\-]+\\.[A-Za-z0-9_\\-]*");
    private static final Pattern BEARER = Pattern.compile("(?i)bearer\\s+\\S+");
    private static final Pattern SECRET_PAIR = Pattern.compile(
            "(?i)(token|password|secret|paymentKey|authorization|api[_-]?key)([\"']?\\s*[:=]\\s*[\"']?)[^\\s\"'&,}]+");
    private static final Pattern ORDER_ID = Pattern.compile("\\bsub_[A-Za-z0-9]+_[A-Za-z0-9]+\\b");
    private static final Pattern OPAQUE = Pattern.compile("[A-Za-z0-9_\\-]{32,}");
    private static final Pattern IPV4 = Pattern.compile("\\b(\\d{1,3})\\.(\\d{1,3})\\.\\d{1,3}\\.\\d{1,3}\\b");

    private final byte[] hmacKey;

    public DemoMasker(AppProperties props) {
        String secret = props.jwt() == null || props.jwt().secret() == null ? "" : props.jwt().secret();
        this.hmacKey = ("demo-mask:" + secret).getBytes(StandardCharsets.UTF_8);
    }

    /** Stable pseudonym for an identifier. "anonymous" is kept (it is a label, not an identity). */
    public String pseudonym(String id) {
        if (id == null || "anonymous".equals(id)) {
            return id;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(hmacKey, "HmacSHA256"));
            return "d_" + HexFormat.of().formatHex(mac.doFinal(id.getBytes(StandardCharsets.UTF_8)), 0, 6);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Looks for the real id behind a pseudonym among the candidates; returns the input when nothing matches. */
    public String resolve(String pseudonymOrId, List<String> candidates) {
        for (String c : candidates) {
            if (pseudonym(c).equals(pseudonymOrId)) {
                return c;
            }
        }
        return pseudonymOrId;
    }

    /**
     * @param hashIds false for ops pages whose ids belong to third parties (Sentry issues, Cost Explorer, GA4)
     */
    public Object mask(Object node, boolean hashIds) {
        if (node instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            boolean workspace = map.containsKey("ownerId");
            for (Map.Entry<?, ?> e : map.entrySet()) {
                String key = String.valueOf(e.getKey());
                String lower = key.toLowerCase();
                Object value = e.getValue();
                if (DROP_KEYS.contains(lower)) {
                    continue;
                }
                if (value instanceof String s) {
                    if (hashIds && ID_KEYS.contains(lower)) {
                        out.put(key, pseudonym(s));
                    } else if (PROVIDER_KEYS.contains(lower)) {
                        out.put(key, REDACTED);
                    } else if (lower.equals("email")) {
                        out.put(key, maskEmail(s));
                    } else if (lower.equals("nickname") || (workspace && lower.equals("name"))) {
                        out.put(key, shorten(s));
                    } else if (lower.equals("rawinput")) {
                        out.put(key, maskString(s.length() > 12 ? s.substring(0, 12) + "…" : s));
                    } else {
                        out.put(key, maskString(s));
                    }
                } else {
                    out.put(key, mask(value, hashIds));
                }
            }
            return out;
        }
        if (node instanceof List<?> list) {
            List<Object> out = new ArrayList<>(list.size());
            for (Object o : list) {
                out.add(mask(o, hashIds));
            }
            return out;
        }
        if (node instanceof String s) {
            return maskString(s);
        }
        return node;
    }

    static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at < 1) {
            return maskString(email);
        }
        String domain = email.substring(at + 1);
        int dot = domain.lastIndexOf('.');
        String maskedDomain = dot > 0
                ? domain.charAt(0) + "***" + domain.substring(dot)
                : (domain.isEmpty() ? "" : domain.charAt(0) + "***");
        return email.charAt(0) + "***@" + maskedDomain;
    }

    static String shorten(String s) {
        String t = s.strip();
        return t.isEmpty() ? t : t.substring(0, t.offsetByCodePoints(0, 1)) + "***";
    }

    /** Pattern masking for free text (log lines, error messages, user input). */
    static String maskString(String s) {
        String out = replace(EMAIL, s, m -> maskEmail(m.group()));
        out = JWT.matcher(out).replaceAll(REDACTED);
        out = BEARER.matcher(out).replaceAll("Bearer " + REDACTED);
        out = SECRET_PAIR.matcher(out).replaceAll("$1$2" + REDACTED);
        out = ORDER_ID.matcher(out).replaceAll("sub_" + REDACTED);
        out = OPAQUE.matcher(out).replaceAll(REDACTED);
        out = IPV4.matcher(out).replaceAll("$1.$2.x.x");
        return out;
    }

    private static String replace(Pattern p, String s, Function<Matcher, String> f) {
        Matcher m = p.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(f.apply(m)));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
