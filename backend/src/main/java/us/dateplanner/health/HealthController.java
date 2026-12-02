package us.dateplanner.health;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import us.dateplanner.common.NoApiPrefix;

/** GET /health (no /api prefix). Always 200; DB failure is reported as status=degraded in the body. */
@RestController
@NoApiPrefix
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);
    private static final long MB = 1024 * 1024;

    private final JdbcTemplate jdbc;
    private final ObjectProvider<ApiBudgetStatusProvider> apiBudget;

    public HealthController(JdbcTemplate jdbc, ObjectProvider<ApiBudgetStatusProvider> apiBudget) {
        this.jdbc = jdbc;
        this.apiBudget = apiBudget;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, String> services = new LinkedHashMap<>();
        String status = "healthy";

        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            services.put("database", "healthy");
        } catch (Exception e) {
            services.put("database", "unhealthy");
            status = "degraded";
            log.error("Database health check failed: {}", e.getMessage());
        }

        Map<String, Object> budgetBody = null;
        ApiBudgetStatusProvider provider = apiBudget.getIfAvailable();
        if (provider != null) {
            try {
                ApiBudgetStatusProvider.Status b = provider.checkMonthlyBudget();
                services.put("apiBudget", "healthy");
                budgetBody = new LinkedHashMap<>();
                budgetBody.put("used", b.used());
                budgetBody.put("budget", b.budget());
                budgetBody.put("remaining", b.remaining());
                budgetBody.put("withinBudget", b.withinBudget());
            } catch (Exception e) {
                services.put("apiBudget", "unhealthy");
                log.error("API budget service check failed: {}", e.getMessage());
            }
        }

        MemoryMXBean mem = ManagementFactory.getMemoryMXBean();
        long heapUsed = mem.getHeapMemoryUsage().getUsed();
        long heapTotal = mem.getHeapMemoryUsage().getCommitted();
        long external = mem.getNonHeapMemoryUsage().getUsed();
        Map<String, String> memory = new LinkedHashMap<>();
        memory.put("rss", Math.round(rssBytes(heapTotal + external) / (double) MB) + "MB");
        memory.put("heapTotal", Math.round(heapTotal / (double) MB) + "MB");
        memory.put("heapUsed", Math.round(heapUsed / (double) MB) + "MB");
        memory.put("external", Math.round(external / (double) MB) + "MB");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status);
        body.put("timestamp", Instant.now().truncatedTo(ChronoUnit.MILLIS).toString());
        body.put("services", services);
        if (budgetBody != null) {
            body.put("apiBudget", budgetBody);
        }
        body.put("memory", memory);
        body.put("uptime", ManagementFactory.getRuntimeMXBean().getUptime() / 1000.0);
        return body;
    }

    /** Resident set size from /proc (Linux containers); falls back to the JVM-committed estimate. */
    private static long rssBytes(long fallback) {
        try {
            for (String line : Files.readAllLines(Path.of("/proc/self/status"))) {
                if (line.startsWith("VmRSS:")) {
                    return Long.parseLong(line.replaceAll("\\D+", "")) * 1024;
                }
            }
        } catch (Exception ignored) {
            // not Linux
        }
        return fallback;
    }
}
