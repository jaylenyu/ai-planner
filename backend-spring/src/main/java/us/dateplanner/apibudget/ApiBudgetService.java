package us.dateplanner.apibudget;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import us.dateplanner.config.AppProperties;
import us.dateplanner.entity.ApiUsage;
import us.dateplanner.health.ApiBudgetStatusProvider;
import us.dateplanner.repository.ApiUsageRepository;

/**
 * Port of NestJS ApiBudgetService.
 *
 * <p>KNOWN-DEFECT: state is instance-local (daily counters and the monthly cost total live in this JVM's memory),
 * so it is inaccurate with more than one instance and resets on restart (the monthly total is reloaded from DB).
 */
@Service
public class ApiBudgetService implements ApiBudgetStatusProvider {

    static final String DAILY_LIMIT_ENDPOINT = "daily-limit";
    static final String ANONYMOUS = "anonymous";
    private static final DateTimeFormatter ISO_MILLIS =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private static final Logger log = LoggerFactory.getLogger(ApiBudgetService.class);

    public record DailyLimitCheck(boolean allowed, int limit, int used, Instant resetTime) {}

    public record UsageStats(Daily daily, Monthly monthly, long totalRequests) {
        public record Daily(long used, int limit) {}

        public record Monthly(double used, double budget, double remaining) {}
    }

    private final ApiUsageRepository usageRepository;
    private final Clock clock;
    private final int dailyLimit;
    private final double monthlyBudget;

    private final Map<String, Integer> dailyUsageCache = new ConcurrentHashMap<>();
    private volatile String lastResetDate;
    private volatile String currentMonth;
    private double currentMonthUsage = 0;

    @Autowired
    public ApiBudgetService(ApiUsageRepository usageRepository, AppProperties props) {
        this(usageRepository, props, Clock.systemDefaultZone());
    }

    ApiBudgetService(ApiUsageRepository usageRepository, AppProperties props, Clock clock) {
        this.usageRepository = usageRepository;
        this.clock = clock;
        this.dailyLimit = props.dailyApiLimit();
        this.monthlyBudget = props.monthlyApiBudget();
        this.lastResetDate = utcDate();
        this.currentMonth = utcDate().substring(0, 7);
    }

    /** NestJS onModuleInit: load this month's spend and prune old rows. */
    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        loadCurrentMonthUsage();
        cleanupOldRecords();
    }

    public DailyLimitCheck checkDailyLimit(String userId, String ipAddress) {
        String today = utcDate();
        if (!today.equals(lastResetDate)) {
            dailyUsageCache.clear();
            lastResetDate = today;
        }

        String cacheKey = cacheKey(userId, ipAddress);
        int usedToday = dailyUsageCache.getOrDefault(cacheKey, 0);

        if (usedToday > 0) {
            return new DailyLimitCheck(usedToday < dailyLimit, dailyLimit, usedToday, nextResetTime());
        }

        try {
            Instant startOfDay = startOfDay();
            long count;
            if (ANONYMOUS.equals(userId)) {
                // Prisma drops `{ userId: undefined }` from `OR: [{ userId }, { ipAddress }]`, leaving only the
                // ipAddress branch (verified against the NestJS build by backend-spring/contract-diff): an anonymous
                // caller is counted by IP alone, not against the global total.
                count = usageRepository.countByIpAddressAndEndpointAndTimestampGreaterThanEqual(
                        ipAddress, DAILY_LIMIT_ENDPOINT, startOfDay);
            } else {
                count = usageRepository.countByUserOrIp(userId, ipAddress, DAILY_LIMIT_ENDPOINT, startOfDay);
            }
            dailyUsageCache.put(cacheKey, (int) count);
            return new DailyLimitCheck(count < dailyLimit, dailyLimit, (int) count, nextResetTime());
        } catch (Exception e) {
            log.error("Error checking daily limit: {}", e.getMessage());
            // Fail-open: allow request if database is unavailable
            return new DailyLimitCheck(true, dailyLimit, 0, nextResetTime());
        }
    }

    @Override
    public synchronized Status checkMonthlyBudget() {
        double used = currentMonthUsage;
        double remaining = monthlyBudget - used;
        return new Status(round4(used), monthlyBudget, round4(Math.max(0, remaining)), used < monthlyBudget);
    }

    /** Rate-limit only: increments the in-memory daily counter without a DB write. */
    public void incrementDailyCount(String userId, String ipAddress) {
        dailyUsageCache.merge(cacheKey(userId, ipAddress), 1, Integer::sum);
    }

    public void recordDailyRequest(String userId, String ipAddress, String userAgent) {
        incrementDailyCount(userId, ipAddress);
        try {
            storeUsageRecord(userId, ipAddress, userAgent, DAILY_LIMIT_ENDPOINT, 0.0);
        } catch (Exception e) {
            log.error("Error recording daily API request: {}", e.getMessage());
        }
    }

    /** Records the actual pipeline cost to DB and updates the monthly total. */
    public void trackRequest(String userId, String ipAddress, String userAgent, double cost) {
        try {
            double used;
            synchronized (this) {
                currentMonthUsage += cost;
                used = currentMonthUsage;
            }

            storeUsageRecord(userId, ipAddress, userAgent, "ai-pipeline", cost);

            if (Math.random() < 0.1) {
                log.info("API Budget: ${}/{} used, ${} remaining",
                        fixed4(used), monthlyBudget, fixed4(monthlyBudget - used));
            }

            if (used > monthlyBudget * 0.8) {
                log.warn("API Budget warning: ${}/{} used ({}%)",
                        fixed4(used), monthlyBudget, Math.round((used / monthlyBudget) * 100));
            }
        } catch (Exception e) {
            log.error("Error tracking API request: {}", e.getMessage());
        }
    }

    /** userId == null means all users (what the controller always passes, see ApiBudgetController). */
    public UsageStats getUsageStats(String userId) {
        Instant today = startOfDay();
        long dailyCount = userId != null
                ? usageRepository.countByUserIdAndEndpointAndTimestampGreaterThanEqual(userId, DAILY_LIMIT_ENDPOINT, today)
                : usageRepository.countByEndpointAndTimestampGreaterThanEqual(DAILY_LIMIT_ENDPOINT, today);
        long totalCount = userId != null
                ? usageRepository.countByUserIdAndEndpoint(userId, DAILY_LIMIT_ENDPOINT)
                : usageRepository.countByEndpoint(DAILY_LIMIT_ENDPOINT);

        double used;
        synchronized (this) {
            used = currentMonthUsage;
        }
        return new UsageStats(
                new UsageStats.Daily(dailyCount, dailyLimit),
                new UsageStats.Monthly(round4(used), monthlyBudget, round4(Math.max(0, monthlyBudget - used))),
                totalCount);
    }

    /** Midnight (server-local) reset of the daily counters. NestJS polled every minute for 00:00. */
    @Scheduled(cron = "0 0 0 * * *")
    public void resetDailyCache() {
        dailyUsageCache.clear();
        lastResetDate = utcDate();
        log.info("Daily usage cache reset");
    }

    /** Month rollover check (NestJS ran it in the same one-minute interval). */
    @Scheduled(fixedRate = 60_000, initialDelay = 60_000)
    public void checkMonthRollover() {
        String month = utcDate().substring(0, 7);
        if (!month.equals(currentMonth)) {
            currentMonth = month;
            synchronized (this) {
                currentMonthUsage = 0;
            }
            log.info("Month changed to {}, resetting monthly usage", month);
        }
    }

    private void loadCurrentMonthUsage() {
        try {
            ZonedDateTime now = ZonedDateTime.now(clock);
            Instant startOfMonth = now.toLocalDate().withDayOfMonth(1).atStartOfDay(now.getZone()).toInstant();
            double sum = usageRepository.sumCostSince(startOfMonth);
            synchronized (this) {
                currentMonthUsage = sum;
            }
            log.info("Loaded monthly usage: ${}", fixed4(sum));
        } catch (Exception e) {
            log.error("Error loading monthly usage: {}", e.getMessage());
            synchronized (this) {
                currentMonthUsage = 0;
            }
        }
    }

    private void cleanupOldRecords() {
        try {
            usageRepository.deleteOlderThan(ZonedDateTime.now(clock).minusMonths(3).toInstant());
            log.info("Cleaned up old API usage records");
        } catch (Exception e) {
            log.error("Error cleaning up old records: {}", e.getMessage());
        }
    }

    private void storeUsageRecord(String userId, String ip, String userAgent, String endpoint, double cost) {
        ApiUsage usage = new ApiUsage();
        usage.setUserId(userId);
        usage.setIpAddress(ip);
        usage.setUserAgent(userAgent);
        usage.setEndpoint(endpoint);
        usage.setCost(cost);
        usageRepository.save(usage);
    }

    private static String cacheKey(String userId, String ipAddress) {
        return !ANONYMOUS.equals(userId) ? userId : ipAddress;
    }

    private String utcDate() {
        return ISO_MILLIS.format(clock.instant()).substring(0, 10);
    }

    private Instant startOfDay() {
        ZonedDateTime now = ZonedDateTime.now(clock);
        return now.toLocalDate().atStartOfDay(now.getZone()).toInstant();
    }

    private Instant nextResetTime() {
        ZonedDateTime now = ZonedDateTime.now(clock);
        return now.toLocalDate().plusDays(1).atStartOfDay(now.getZone()).toInstant();
    }

    private static double round4(double v) {
        return Math.round(v * 10_000d) / 10_000d;
    }

    private static String fixed4(double v) {
        return String.format(java.util.Locale.ROOT, "%.4f", v);
    }

    static String isoMillis(Instant instant) {
        return ISO_MILLIS.format(instant);
    }
}
