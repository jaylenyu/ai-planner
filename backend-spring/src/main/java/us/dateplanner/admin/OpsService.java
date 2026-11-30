package us.dateplanner.admin;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import us.dateplanner.admin.OpsResponses.CostPoint;
import us.dateplanner.admin.OpsResponses.LogLine;
import us.dateplanner.config.AppProperties;

/** Ops half of admin.service.ts: CloudWatch logs, Cost Explorer, Sentry and API-usage/OpenRouter. */
@Service
public class OpsService {

    static final long COST_TTL_MS = 15 * 60 * 1000L;
    static final long SENTRY_TTL_MS = 5 * 60 * 1000L;
    private static final Pattern ERROR_RE = Pattern.compile("\\b(error|exception|fatal)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern WARN_RE = Pattern.compile("\\b(warn|warning)\\b", Pattern.CASE_INSENSITIVE);

    private record CachedCost(long expiresAt, OpsResponses.Cost data) {}

    private record CachedSentry(long expiresAt, OpsResponses.Sentry data) {}

    private final AdminRepository repo;
    private final CloudWatchLogsGateway cloudWatch;
    private final CostExplorerGateway costExplorer;
    private final SentryClient sentry;
    private final OpenRouterUsageClient openRouter;
    private final AppProperties props;
    private final Clock clock;

    private final Map<String, CachedCost> costCache = new HashMap<>();
    private CachedSentry sentryCache;

    @Autowired
    public OpsService(AdminRepository repo, CloudWatchLogsGateway cloudWatch, CostExplorerGateway costExplorer,
                      SentryClient sentry, OpenRouterUsageClient openRouter, AppProperties props) {
        this(repo, cloudWatch, costExplorer, sentry, openRouter, props, Clock.systemDefaultZone());
    }

    OpsService(AdminRepository repo, CloudWatchLogsGateway cloudWatch, CostExplorerGateway costExplorer,
               SentryClient sentry, OpenRouterUsageClient openRouter, AppProperties props, Clock clock) {
        this.repo = repo;
        this.cloudWatch = cloudWatch;
        this.costExplorer = costExplorer;
        this.sentry = sentry;
        this.openRouter = openRouter;
        this.props = props;
        this.clock = clock;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private AppProperties.Aws aws() {
        return props.aws();
    }

    /** AWS_REGION unset => AWS integrations are disabled (original getAwsClientConfig() === null). */
    private String region() {
        String r = aws() == null ? "" : trim(aws().region());
        return r.isEmpty() ? null : r;
    }

    private String accessKeyId() {
        return trim(aws().accessKeyId());
    }

    private String secretAccessKey() {
        return trim(aws().secretAccessKey());
    }

    private static final java.time.format.DateTimeFormatter ISO_MILLIS =
            java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    /** JS Date#toISOString(). */
    static String iso(Instant i) {
        return ISO_MILLIS.format(i);
    }

    static String inferLogLevel(String message) {
        if (ERROR_RE.matcher(message).find()) {
            return "ERROR";
        }
        return WARN_RE.matcher(message).find() ? "WARN" : "INFO";
    }

    // ---------------------------------------------------------------- logs

    public OpsResponses.Logs getOpsLogs(String container, String search) {
        String region = region();
        String logGroup = trim("backend".equals(container) ? aws() == null ? null : aws().cloudwatchLogGroupBackend()
                : aws() == null ? null : aws().cloudwatchLogGroupFrontend());
        String echoSearch = search == null ? "" : search;

        if (region != null && !logGroup.isEmpty()) {
            try {
                List<LogLine> lines = cloudWatch.filterLogEvents(region, accessKeyId(), secretAccessKey(), logGroup,
                                search == null || search.isEmpty() ? null : search, 50).stream()
                        .map(e -> new LogLine(
                                iso(e.timestamp() != null && e.timestamp() != 0 ? Instant.ofEpochMilli(e.timestamp()) : clock.instant()),
                                inferLogLevel(e.message() == null ? "" : e.message()),
                                e.message() == null ? "" : e.message(), null))
                        .toList();
                return new OpsResponses.Logs(true, true, "cloudwatch", container, echoSearch, null, lines);
            } catch (Exception e) {
                return new OpsResponses.Logs(true, false, "fallback", container, echoSearch,
                        e.getMessage() != null ? e.getMessage() : "CloudWatch 로그를 불러오지 못했습니다.", List.of());
            }
        }

        List<LogLine> lines = repo.recentApiUsage(search, 25).stream()
                .map(row -> new LogLine(
                        iso((Instant) row.get("timestamp")),
                        ((Number) row.get("cost")).doubleValue() > 0.03 ? "WARN" : "INFO",
                        "[" + row.get("endpoint") + "] " + row.get("userAgent"), row))
                .toList();
        return new OpsResponses.Logs(false, false, "fallback", container, echoSearch,
                "CloudWatch 로그가 설정되지 않았습니다.", lines);
    }

    // ---------------------------------------------------------------- cost

    private OpsResponses.Cost fallbackCost(Instant start, Instant end, boolean configured, String error) {
        List<Map<String, Object>> rows = repo.apiUsageBetween(start, end);
        double total = 0;
        Map<String, Double> byService = new LinkedHashMap<>();
        TreeMap<String, Double> byDate = new TreeMap<>();
        for (Map<String, Object> row : rows) {
            double cost = ((Number) row.get("cost")).doubleValue();
            String endpoint = (String) row.get("endpoint");
            String service = endpoint.startsWith("/plan") ? "Plan API"
                    : endpoint.startsWith("/auth") ? "Auth"
                    : endpoint.startsWith("/payment") ? "Payment" : "Other";
            total += cost;
            byService.merge(service, cost, Double::sum);
            byDate.merge(((Instant) row.get("timestamp")).atZone(ZoneOffset.UTC).toLocalDate().toString(), cost, Double::sum);
        }
        List<CostPoint> points = byDate.entrySet().stream().map(e -> new CostPoint(e.getKey(), e.getValue())).toList();
        return new OpsResponses.Cost(configured, false, "fallback", "USD", total, total, 0, byService, points, error);
    }

    public OpsResponses.Cost getOpsCost(boolean refresh) {
        String region = region();
        Instant now = clock.instant();
        ZonedDateTime local = now.atZone(clock.getZone());
        Instant monthStart = local.withDayOfMonth(1).toLocalDate().atStartOfDay(clock.getZone()).toInstant();
        String cacheKey = utcDate(monthStart);
        CachedCost cached = costCache.get(cacheKey);
        if (!refresh && cached != null && cached.expiresAt() > clock.millis()) {
            return cached.data();
        }

        if (region != null) {
            try {
                List<CostExplorerGateway.Group> groups = costExplorer.dailyCostByService(region, accessKeyId(),
                        secretAccessKey(), cacheKey, utcDate(now.plusSeconds(24 * 3600)));
                Map<String, Double> byService = new LinkedHashMap<>();
                Map<String, Double> pointsByDate = new TreeMap<>();
                for (CostExplorerGateway.Group g : groups) {
                    double cost = parseAmount(g.amount());
                    byService.merge(g.service(), cost, Double::sum);
                    pointsByDate.merge(g.date(), cost, Double::sum);
                }
                double total = byService.values().stream().mapToDouble(Double::doubleValue).sum();
                List<CostPoint> points = pointsByDate.entrySet().stream()
                        .map(e -> new CostPoint(e.getKey(), e.getValue())).toList();
                OpsResponses.Cost data = new OpsResponses.Cost(true, true, "cost-explorer", "USD", total, total, 0,
                        byService, points, null);
                costCache.put(cacheKey, new CachedCost(clock.millis() + COST_TTL_MS, data));
                return data;
            } catch (Exception e) {
                return fallbackCost(monthStart, now, true,
                        e.getMessage() != null ? e.getMessage() : "Cost Explorer를 불러오지 못했습니다.");
            }
        }
        return fallbackCost(monthStart, now, false, "Cost Explorer가 설정되지 않았습니다.");
    }

    private static String utcDate(Instant i) {
        return LocalDate.ofInstant(i, ZoneOffset.UTC).toString();
    }

    private static double parseAmount(String amount) {
        if (amount == null || amount.isEmpty()) {
            return 0;
        }
        try {
            return Double.parseDouble(amount);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    // ---------------------------------------------------------------- sentry

    public synchronized OpsResponses.Sentry getOpsSentry() {
        if (sentryCache != null && sentryCache.expiresAt() > clock.millis()) {
            return sentryCache.data();
        }
        AppProperties.Sentry cfg = props.sentry();
        String token = cfg == null ? "" : trim(cfg.authToken());
        String org = cfg == null ? "" : trim(cfg.org());
        String projectsRaw = cfg == null ? "" : trim(cfg.project());
        if (token.isEmpty() || org.isEmpty() || projectsRaw.isEmpty()) {
            return new OpsResponses.Sentry(false, false, "Sentry가 설정되지 않았습니다.", 0, List.of());
        }
        List<String> projects = new ArrayList<>();
        for (String p : projectsRaw.split(",")) {
            if (!p.trim().isEmpty()) {
                projects.add(p.trim());
            }
        }
        try {
            List<SentryClient.Issue> all = new ArrayList<>(sentry.fetchUnresolvedIssues(token, org, projects));
            all.sort(Comparator.comparing((SentryClient.Issue i) -> parseTime(i.lastSeen())).reversed());
            OpsResponses.Sentry result = new OpsResponses.Sentry(true, true, null, all.size(), all.stream()
                    .map(i -> new OpsResponses.SentryIssue(i.id(), i.title(), parseCount(i.count()), i.firstSeen(),
                            i.lastSeen(), i.permalink()))
                    .toList());
            sentryCache = new CachedSentry(clock.millis() + SENTRY_TTL_MS, result);
            return result;
        } catch (Exception e) {
            return new OpsResponses.Sentry(true, false,
                    e.getMessage() != null ? e.getMessage() : "Sentry API 요청에 실패했습니다.", 0, List.of());
        }
    }

    private static long parseTime(String iso) {
        try {
            return Instant.parse(iso).toEpochMilli();
        } catch (Exception e) {
            return 0;
        }
    }

    private static long parseCount(String c) {
        try {
            return Long.parseLong(c);
        } catch (Exception e) {
            return 0;
        }
    }

    // ---------------------------------------------------------------- api usage

    public Map<String, Object> getApiUsageOverview() {
        Instant start = clock.instant().minusSeconds(30L * 24 * 3600);
        Map<String, Map<String, Object>> totalsByDay = repo.apiUsageTotalsByDay(start);
        List<Map<String, Object>> topUsers = repo.topApiUsers(start, 10);

        OpsResponses.OpenRouter or = new OpsResponses.OpenRouter(false, null, null);
        String key = trim(props.openrouterApiKey());
        if (!key.isEmpty()) {
            try {
                or = new OpsResponses.OpenRouter(true, openRouter.fetchUsage(key), null);
            } catch (OpenRouterUsageClient.HttpStatusException e) {
                or = new OpsResponses.OpenRouter(true, null, e.getMessage());
            } catch (Exception e) {
                or = new OpsResponses.OpenRouter(true, null, String.valueOf(e));
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("totalsByDay", totalsByDay);
        out.put("topUsers", topUsers);
        out.put("openrouter", or);
        return out;
    }
}
