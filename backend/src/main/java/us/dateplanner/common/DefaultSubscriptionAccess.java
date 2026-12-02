package us.dateplanner.common;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Fallback until the payment module provides its own bean (mark that one @Primary): reads the stored status
 * without the lifecycle sync PaymentService.getStatus performs.
 */
@Component
public class DefaultSubscriptionAccess implements SubscriptionAccess {

    private final JdbcTemplate jdbc;

    public DefaultSubscriptionAccess(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean hasAccess(String userId) {
        List<String> status = jdbc.queryForList(
                "SELECT \"status\" FROM \"Subscription\" WHERE \"userId\" = ?", String.class, userId);
        return !status.isEmpty() && ("active".equals(status.get(0)) || "grace".equals(status.get(0)));
    }
}
