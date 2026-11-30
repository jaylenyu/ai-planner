package us.dateplanner.health;

/**
 * Hook for the ApiBudget module (not part of the scaffold). When a bean implementing this exists,
 * /health reports "apiBudget" like the NestJS controller; otherwise that section is omitted.
 */
public interface ApiBudgetStatusProvider {

    Status checkMonthlyBudget();

    record Status(double used, double budget, double remaining, boolean withinBudget) {}
}
