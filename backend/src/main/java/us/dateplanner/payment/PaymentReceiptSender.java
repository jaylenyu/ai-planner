package us.dateplanner.payment;

import java.time.Instant;

/**
 * Port for EmailService.sendPaymentReceipt (the email module is owned elsewhere). If no bean implements it,
 * PaymentService logs and skips the receipt instead of failing the payment.
 */
public interface PaymentReceiptSender {

    void sendPaymentReceipt(PaymentReceipt receipt) throws Exception;

    record PaymentReceipt(
            String to,
            String orderId,
            String paymentKey,
            int amount,
            String method,
            Instant paidAt,
            Instant currentPeriodEnd) {}
}
