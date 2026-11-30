package us.dateplanner.admin;

import java.io.File;
import java.time.Clock;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import us.dateplanner.admin.OpsResponses.Ga4Acquisition;
import us.dateplanner.admin.OpsResponses.Ga4Summary;
import us.dateplanner.admin.OpsResponses.Ga4TopPage;
import us.dateplanner.admin.OpsResponses.Ga4TrendPoint;
import us.dateplanner.config.AppProperties;

/** Port of ga4.service.ts. Unconfigured => empty "configured:false" response; SDK calls go through Ga4Gateway. */
@Service
public class Ga4Service {

    static final long SUMMARY_TTL_MS = 5 * 60 * 1000L;
    static final long DETAIL_TTL_MS = 15 * 60 * 1000L;
    static final Ga4Summary EMPTY_SUMMARY = new Ga4Summary(0, 0, 0);

    private record Cached<T>(long expiresAt, T data) {}

    private final Ga4Gateway gateway;
    private final AppProperties.Ga4 props;
    private final Clock clock;

    private Cached<Ga4Summary> summaryCache;
    private Cached<List<Ga4TrendPoint>> trendCache;
    private Cached<List<Ga4TopPage>> topPagesCache;
    private Cached<List<Ga4Acquisition>> acquisitionCache;

    @Autowired
    public Ga4Service(Ga4Gateway gateway, AppProperties props) {
        this(gateway, props.ga4(), Clock.systemUTC());
    }

    Ga4Service(Ga4Gateway gateway, AppProperties.Ga4 props, Clock clock) {
        this.gateway = gateway;
        this.props = props == null ? new AppProperties.Ga4(null, null, null, null) : props;
        this.clock = clock;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private String propertyId() {
        String id = trim(props.propertyId());
        if (id.isEmpty()) {
            return null;
        }
        return id.startsWith("properties/") ? id : "properties/" + id;
    }

    private boolean hasInlineCredentials() {
        return !trim(props.clientEmail()).isEmpty() && props.privateKey() != null && !props.privateKey().isEmpty();
    }

    private String credentialsFile() {
        String path = trim(props.credentialsFile());
        if (path.isEmpty()) {
            return null;
        }
        File f = new File(path);
        return f.isFile() && f.length() > 0 ? path : null;
    }

    private boolean configured() {
        return propertyId() != null && (hasInlineCredentials() || credentialsFile() != null);
    }

    private Ga4Gateway.Auth auth() {
        String file = credentialsFile();
        if (file != null) {
            return new Ga4Gateway.Auth(file, null, null);
        }
        return new Ga4Gateway.Auth(null, trim(props.clientEmail()), props.privateKey().replace("\\n", "\n"));
    }

    private long now() {
        return clock.millis();
    }

    private List<Ga4Gateway.Row> run(Ga4Gateway.Query q) {
        return gateway.runReport(auth(), propertyId(), q);
    }

    private static double metric(Ga4Gateway.Row row, int i) {
        if (row == null || row.metrics().size() <= i || row.metrics().get(i) == null || row.metrics().get(i).isEmpty()) {
            return 0;
        }
        try {
            return Double.parseDouble(row.metrics().get(i));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private static String dimension(Ga4Gateway.Row row, int i) {
        return row.dimensions().size() > i && row.dimensions().get(i) != null ? row.dimensions().get(i) : "";
    }

    static String formatDate(String v) {
        return v.length() != 8 ? v : v.substring(0, 4) + "-" + v.substring(4, 6) + "-" + v.substring(6, 8);
    }

    private double single(String start, String metricName) {
        List<Ga4Gateway.Row> rows = run(new Ga4Gateway.Query(start, "today", List.of(), List.of(metricName), null, null, false, false));
        return metric(rows.isEmpty() ? null : rows.get(0), 0);
    }

    synchronized Ga4Summary getSummary() {
        if (summaryCache != null && summaryCache.expiresAt() > now()) {
            return summaryCache.data();
        }
        Ga4Summary data = new Ga4Summary(single("today", "activeUsers"), single("6daysAgo", "sessions"),
                single("29daysAgo", "bounceRate"));
        summaryCache = new Cached<>(now() + SUMMARY_TTL_MS, data);
        return data;
    }

    synchronized List<Ga4TrendPoint> getTrend() {
        if (trendCache != null && trendCache.expiresAt() > now()) {
            return trendCache.data();
        }
        List<Ga4TrendPoint> data = run(new Ga4Gateway.Query("29daysAgo", "today", List.of("date"), List.of("activeUsers"),
                null, "date", false, false)).stream()
                .map(r -> new Ga4TrendPoint(formatDate(dimension(r, 0)), metric(r, 0))).toList();
        trendCache = new Cached<>(now() + DETAIL_TTL_MS, data);
        return data;
    }

    synchronized List<Ga4TopPage> getTopPages() {
        if (topPagesCache != null && topPagesCache.expiresAt() > now()) {
            return topPagesCache.data();
        }
        List<Ga4TopPage> data = run(new Ga4Gateway.Query("29daysAgo", "today", List.of("pagePath"), List.of("screenPageViews"),
                10, "screenPageViews", true, true)).stream()
                .map(r -> new Ga4TopPage(orElse(dimension(r, 0), "/"), metric(r, 0))).toList();
        topPagesCache = new Cached<>(now() + DETAIL_TTL_MS, data);
        return data;
    }

    synchronized List<Ga4Acquisition> getAcquisition() {
        if (acquisitionCache != null && acquisitionCache.expiresAt() > now()) {
            return acquisitionCache.data();
        }
        List<Ga4Acquisition> data = run(new Ga4Gateway.Query("29daysAgo", "today", List.of("sessionDefaultChannelGroup"),
                List.of("sessions"), 10, "sessions", true, true)).stream()
                .map(r -> new Ga4Acquisition(orElse(dimension(r, 0), "Unassigned"), metric(r, 0))).toList();
        acquisitionCache = new Cached<>(now() + DETAIL_TTL_MS, data);
        return data;
    }

    private static String orElse(String v, String fallback) {
        return v.isEmpty() ? fallback : v;
    }

    public OpsResponses.Ga4 getOverview() {
        if (!configured()) {
            return new OpsResponses.Ga4(false, false, "GA4가 설정되지 않았습니다.", EMPTY_SUMMARY, List.of(), List.of(), List.of());
        }
        try {
            return new OpsResponses.Ga4(true, true, null, getSummary(), getTrend(), getTopPages(), getAcquisition());
        } catch (Exception e) {
            return new OpsResponses.Ga4(true, false,
                    e.getMessage() != null ? e.getMessage() : "GA4 Data API 요청에 실패했습니다.",
                    EMPTY_SUMMARY, List.of(), List.of(), List.of());
        }
    }
}
