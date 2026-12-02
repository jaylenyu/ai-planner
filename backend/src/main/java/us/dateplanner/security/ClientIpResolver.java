package us.dateplanner.security;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import org.springframework.stereotype.Component;
import us.dateplanner.config.SecurityProperties;

/**
 * Single source of the client IP for rate limits, lockouts, budgets and CAPTCHA.
 *
 * <p>Default: the socket address only (X-Forwarded-For is ignored, so a client cannot choose its own bucket).
 * With {@code app.security.client-ip.trust-forwarded-for=true} the header is used, but only when the socket peer is
 * a private/loopback address (i.e. the reverse proxy, not an Internet client reaching the container directly),
 * and the entry {@code trusted-hops} from the right is taken, never the first (client-supplied) one. With nginx
 * overwriting the header ({@code proxy_set_header X-Forwarded-For $remote_addr;}) the header has exactly one entry
 * and hops=1 selects it; with {@code $proxy_add_x_forwarded_for} the rightmost entry is still the one nginx added.
 */
@Component
public class ClientIpResolver {

    private final boolean trustForwardedFor;
    private final int hops;

    public ClientIpResolver(SecurityProperties props) {
        this.trustForwardedFor = props.clientIp().trustForwardedFor();
        this.hops = Math.max(1, props.clientIp().trustedHops());
    }

    public String resolve(HttpServletRequest req) {
        String remote = req.getRemoteAddr() == null ? "unknown" : req.getRemoteAddr();
        if (!trustForwardedFor || !isInternal(remote)) {
            return remote;
        }
        String xff = req.getHeader("X-Forwarded-For");
        if (xff == null || xff.isBlank()) {
            return remote;
        }
        List<String> parts = java.util.Arrays.stream(xff.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        if (parts.size() < hops) {
            return remote;
        }
        String candidate = parts.get(parts.size() - hops);
        return looksLikeIp(candidate) ? candidate : remote;
    }

    static boolean isInternal(String addr) {
        try {
            if (!looksLikeIp(addr)) return false;
            InetAddress a = InetAddress.getByName(addr);
            return a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress()
                    || (a.getAddress().length == 16 && (a.getAddress()[0] & 0xfe) == 0xfc); // fc00::/7
        } catch (UnknownHostException e) {
            return false;
        }
    }

    /** Cheap literal check so no DNS lookup is ever triggered by a header value. */
    static boolean looksLikeIp(String s) {
        if (s == null || s.isEmpty() || s.length() > 45) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || c == '.' || c == ':'
                    || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!ok) return false;
        }
        return s.indexOf('.') >= 0 || s.indexOf(':') >= 0;
    }
}
