package us.dateplanner.admin;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;

/** Response shapes of the /admin/ops/* endpoints (same keys as the NestJS types). */
public final class OpsResponses {

    private OpsResponses() {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LogLine(String timestamp, String level, String message, Object raw) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Logs(boolean configured, boolean available, String source, String container, String search,
                       String error, List<LogLine> lines) {}

    public record CostPoint(String date, double cost) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Cost(boolean configured, boolean available, String source, String currency, double total,
                       double monthly, double deltaPct, Map<String, Double> byService, List<CostPoint> points,
                       String error) {}

    public record SentryIssue(String id, String title, long count, String firstSeen, String lastSeen,
                              String permalink) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Sentry(boolean configured, boolean available, String error, int totalCount,
                         List<SentryIssue> issues) {}

    public record Ga4Summary(double todayActiveUsers, double sevenDaySessions, double thirtyDayBounceRate) {}

    public record Ga4TrendPoint(String date, double activeUsers) {}

    public record Ga4TopPage(String path, double views) {}

    public record Ga4Acquisition(String channel, double sessions) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Ga4(boolean configured, boolean available, String error, Ga4Summary summary,
                      List<Ga4TrendPoint> trend, List<Ga4TopPage> topPages, List<Ga4Acquisition> acquisition) {}

    /** usage serialized as null when unavailable (the key is always present, like the original). */
    public record OpenRouter(boolean configured, Double usage, @JsonInclude(JsonInclude.Include.NON_NULL) String error) {}
}
