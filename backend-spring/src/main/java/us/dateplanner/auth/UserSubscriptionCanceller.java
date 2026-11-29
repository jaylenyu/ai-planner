package us.dateplanner.auth;

/**
 * Hook for DELETE /auth/me: cancels the user's active subscription (PaymentService.cancelByUser in NestJS).
 * The payment module provides the bean; when none is registered, cancellation is skipped (it is best-effort).
 */
public interface UserSubscriptionCanceller {

    void cancelByUser(String userId);
}
