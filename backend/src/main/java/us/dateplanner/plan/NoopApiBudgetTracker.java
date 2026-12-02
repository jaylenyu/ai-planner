package us.dateplanner.plan;

import org.springframework.stereotype.Component;

/** Fallback until the ApiBudget module provides its own bean (mark that one @Primary). */
@Component
class NoopApiBudgetTracker implements ApiBudgetTracker {

    @Override
    public void trackRequest(String userId, String ipAddress, String userAgent, double cost) {}
}
