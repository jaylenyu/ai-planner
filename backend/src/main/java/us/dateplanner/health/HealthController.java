package us.dateplanner.health;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import us.dateplanner.common.NoApiPrefix;

/**
 * GET /health (no /api prefix). Always 200; DB failure is reported as status=degraded in the body. Public, so it only
 * exposes DB health (no memory, uptime or API budget).
 */
@RestController
@NoApiPrefix
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);

    private final JdbcTemplate jdbc;

    public HealthController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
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

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status);
        body.put("timestamp", Instant.now().truncatedTo(ChronoUnit.MILLIS).toString());
        body.put("services", services);
        return body;
    }
}
