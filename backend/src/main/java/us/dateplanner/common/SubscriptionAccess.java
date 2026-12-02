package us.dateplanner.common;

/** Port to the payment module: PaymentService.getStatus(userId).hasAccess. */
public interface SubscriptionAccess {

    boolean hasAccess(String userId);
}
