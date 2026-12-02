package us.dateplanner.plan;

/** Port to the ApiBudget module: ApiBudgetService.trackRequest(userId, ip, userAgent, cost). */
public interface ApiBudgetTracker {

    void trackRequest(String userId, String ipAddress, String userAgent, double cost);
}
