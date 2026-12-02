package us.dateplanner.payment;

import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

/** Request/response shapes of the payment module (field names match NestJS payment.types.ts). */
public final class PaymentDtos {

    private PaymentDtos() {}

    /** Validation messages mirror class-validator defaults (@IsString, @IsNumber, @Min(1)). */
    public record ConfirmPaymentRequest(
            @NotNull(message = "paymentKey must be a string")
            @Size(max = 200, message = "paymentKey must be shorter than or equal to 200 characters")
            String paymentKey,
            @NotNull(message = "orderId must be a string")
            @Size(max = 64, message = "orderId must be shorter than or equal to 64 characters")
            String orderId,
            @NotNull(message = "amount must be a number conforming to the specified constraints")
            @DecimalMin(value = "1", message = "amount must not be less than 1")
            Double amount) {}

    public record SubscriptionDto(
            String id,
            String userId,
            String planCode,
            String status,
            java.time.Instant currentPeriodEnd,
            java.time.Instant graceEndsAt,
            java.time.Instant cancelledAt,
            java.time.Instant createdAt,
            java.time.Instant updatedAt) {}

    public record SubscriptionStatusResponse(SubscriptionDto subscription, boolean hasAccess, int monthlyAmount) {}

    public record PaymentSummary(String id, int amount, String status, String method) {}

    /** Flattened like Nest's `PreparePaymentResponse extends SubscriptionStatusResponse`. */
    public record PreparePaymentResponse(
            SubscriptionDto subscription,
            boolean hasAccess,
            int monthlyAmount,
            String orderId,
            String customerKey,
            String orderName,
            PaymentSummary payment) {}

    public record WebhookAck(boolean received) {}
}
