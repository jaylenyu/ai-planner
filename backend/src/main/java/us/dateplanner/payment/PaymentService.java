package us.dateplanner.payment;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;
import us.dateplanner.common.ApiException;
import us.dateplanner.config.AppProperties;
import us.dateplanner.entity.Payment;
import us.dateplanner.entity.Subscription;
import us.dateplanner.payment.PaymentDtos.ConfirmPaymentRequest;
import us.dateplanner.payment.PaymentDtos.PaymentSummary;
import us.dateplanner.payment.PaymentDtos.PreparePaymentResponse;
import us.dateplanner.payment.PaymentDtos.SubscriptionDto;
import us.dateplanner.payment.PaymentDtos.SubscriptionStatusResponse;
import us.dateplanner.payment.PaymentDtos.WebhookAck;
import us.dateplanner.repository.PaymentRepository;
import us.dateplanner.repository.SubscriptionRepository;

/** Port of NestJS PaymentService (subscription lifecycle, Toss confirm, webhook). */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    static final int DEFAULT_MONTHLY_AMOUNT = 3900;
    static final String PLAN_CODE = "couple_monthly";
    private static final Duration GRACE_PERIOD = Duration.ofDays(3);
    private static final Duration SUBSCRIPTION_WINDOW = Duration.ofDays(30);

    private final PaymentRepository payments;
    private final SubscriptionRepository subscriptions;
    private final TossPaymentsClient toss;
    private final ObjectProvider<PaymentReceiptSender> receiptSender;
    private final TransactionOperations tx;
    private final AppProperties props;
    private final Environment env;
    private final Clock clock;

    @Autowired
    public PaymentService(
            PaymentRepository payments,
            SubscriptionRepository subscriptions,
            TossPaymentsClient toss,
            ObjectProvider<PaymentReceiptSender> receiptSender,
            TransactionOperations tx,
            AppProperties props,
            Environment env) {
        this(payments, subscriptions, toss, receiptSender, tx, props, env, Clock.systemUTC());
    }

    PaymentService(
            PaymentRepository payments,
            SubscriptionRepository subscriptions,
            TossPaymentsClient toss,
            ObjectProvider<PaymentReceiptSender> receiptSender,
            TransactionOperations tx,
            AppProperties props,
            Environment env,
            Clock clock) {
        this.payments = payments;
        this.subscriptions = subscriptions;
        this.toss = toss;
        this.receiptSender = receiptSender;
        this.tx = tx;
        this.props = props;
        this.env = env;
        this.clock = clock;
    }

    /** SUBSCRIPTION_MONTHLY_AMOUNT override, falling back to 3900 for missing/invalid/non-positive values. */
    int monthlyAmount() {
        String raw = env.getProperty("SUBSCRIPTION_MONTHLY_AMOUNT");
        raw = raw == null ? "" : raw.trim();
        if (raw.isEmpty()) {
            return DEFAULT_MONTHLY_AMOUNT;
        }
        try {
            double parsed = Double.parseDouble(raw);
            return Double.isFinite(parsed) && parsed > 0 ? (int) Math.round(parsed) : DEFAULT_MONTHLY_AMOUNT;
        } catch (NumberFormatException e) {
            return DEFAULT_MONTHLY_AMOUNT;
        }
    }

    private String tossSecretKey() {
        String key = props.tossSecretKey();
        return key == null ? "" : key.trim();
    }

    /** NODE_ENV=production in NestJS; a Spring "prod"/"production" profile is also treated as production. */
    private boolean isProduction() {
        if ("production".equals(env.getProperty("NODE_ENV"))) {
            return true;
        }
        return List.of(env.getActiveProfiles()).stream().anyMatch(p -> p.equals("prod") || p.equals("production"));
    }

    /** Millisecond precision like JS Date, so values match what TIMESTAMP(3) columns store. */
    private Instant now() {
        return clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
    }

    private Subscription ensureSubscription(String userId) {
        return subscriptions.findByUserId(userId).orElseGet(() -> {
            Subscription created = new Subscription();
            created.setUserId(userId);
            created.setPlanCode(PLAN_CODE);
            created.setStatus("inactive");
            try {
                return subscriptions.saveAndFlush(created);
            } catch (DataIntegrityViolationException e) {
                // lost an upsert race against a concurrent request
                return subscriptions.findByUserId(userId).orElseThrow(() -> e);
            }
        });
    }

    private Subscription syncLifecycle(Subscription subscription) {
        Instant now = now();
        String nextStatus = subscription.getStatus();
        Instant nextGraceEndsAt = subscription.getGraceEndsAt();

        if ("active".equals(nextStatus)
                && subscription.getCurrentPeriodEnd() != null
                && !subscription.getCurrentPeriodEnd().isAfter(now)) {
            nextStatus = "grace";
            nextGraceEndsAt = nextGraceEndsAt != null ? nextGraceEndsAt : now.plus(GRACE_PERIOD);
        }

        if ("grace".equals(nextStatus) && nextGraceEndsAt != null && !nextGraceEndsAt.isAfter(now)) {
            nextStatus = "expired";
        }

        if (!nextStatus.equals(subscription.getStatus())
                || !java.util.Objects.equals(nextGraceEndsAt, subscription.getGraceEndsAt())) {
            subscription.setStatus(nextStatus);
            subscription.setGraceEndsAt(nextGraceEndsAt);
            return subscriptions.save(subscription);
        }
        return subscription;
    }

    private static SubscriptionDto mapSubscription(Subscription s) {
        return new SubscriptionDto(s.getId(), s.getUserId(), s.getPlanCode(), s.getStatus(),
                s.getCurrentPeriodEnd(), s.getGraceEndsAt(), s.getCancelledAt(), s.getCreatedAt(), s.getUpdatedAt());
    }

    private SubscriptionStatusResponse toStatusResponse(Subscription s) {
        return new SubscriptionStatusResponse(
                mapSubscription(s),
                "active".equals(s.getStatus()) || "grace".equals(s.getStatus()),
                monthlyAmount());
    }

    private String createOrderId(String userId) {
        String safeId = userId.replaceAll("[^a-zA-Z0-9]", "");
        safeId = safeId.length() > 12 ? safeId.substring(0, 12) : safeId;
        if (safeId.isEmpty()) {
            safeId = "user";
        }
        return "sub_" + safeId + "_" + clock.millis();
    }

    private Map<String, Object> confirmWithToss(ConfirmPaymentRequest dto) {
        String secret = tossSecretKey();
        if (secret.isEmpty()) {
            if (isProduction()) {
                throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "TOSS_SECRET_KEY가 설정되지 않았습니다.");
            }
            // Non-production without a key: pretend Toss approved (same dev behaviour as NestJS).
            Map<String, Object> mock = new LinkedHashMap<>();
            mock.put("paymentKey", dto.paymentKey());
            mock.put("orderId", dto.orderId());
            mock.put("method", "TOSSPAY");
            mock.put("totalAmount", jsonNumber(dto.amount()));
            mock.put("status", "DONE");
            mock.put("approvedAt", now().toString());
            mock.put("requestedAt", now().toString());
            return mock;
        }
        return toss.confirm(secret, dto.paymentKey(), dto.orderId(), jsonNumber(dto.amount()));
    }

    /** JS numbers serialize 3900 as "3900", not "3900.0". */
    private static Number jsonNumber(double value) {
        return value == Math.rint(value) && Math.abs(value) < 1e15 ? (Number) (long) value : (Number) value;
    }

    public PreparePaymentResponse prepare(String userId) {
        Subscription subscription = ensureSubscription(userId);
        String orderId = createOrderId(userId);
        Payment payment = new Payment();
        payment.setUserId(userId);
        payment.setSubscriptionId(subscription.getId());
        payment.setOrderId(orderId);
        payment.setAmount(monthlyAmount());
        payment.setMethod("TOSSPAY");
        payment.setStatus("READY");
        Payment saved = payments.save(payment);

        SubscriptionStatusResponse status = toStatusResponse(subscription);
        return new PreparePaymentResponse(
                status.subscription(), status.hasAccess(), status.monthlyAmount(),
                orderId, userId, "DatePlanner 커플 플랜",
                new PaymentSummary(saved.getId(), saved.getAmount(), saved.getStatus(), saved.getMethod()));
    }

    public SubscriptionStatusResponse confirm(String userId, ConfirmPaymentRequest dto) {
        Payment payment = payments.findDetailedByOrderId(dto.orderId()).orElse(null);

        if (payment == null || !userId.equals(payment.getSubscription().getUserId())) {
            throw ApiException.notFound("결제 정보를 찾을 수 없습니다.");
        }

        if (payment.getAmount() == null || payment.getAmount().doubleValue() != dto.amount()) {
            throw ApiException.badRequest("결제 금액이 일치하지 않습니다.");
        }

        if ("DONE".equals(payment.getStatus()) && dto.paymentKey().equals(payment.getPaymentKey())) {
            Subscription subscription = subscriptions.findByUserId(userId)
                    .orElseThrow(() -> ApiException.notFound("구독 정보를 찾을 수 없습니다."));
            return toStatusResponse(syncLifecycle(subscription));
        }

        Map<String, Object> confirmed = confirmWithToss(dto);
        Instant now = now();
        Subscription subscription = payment.getSubscription();
        Instant baseDate = subscription.getCurrentPeriodEnd() != null
                && subscription.getCurrentPeriodEnd().isAfter(now)
                ? subscription.getCurrentPeriodEnd()
                : now;
        Instant nextPeriodEnd = baseDate.plus(SUBSCRIPTION_WINDOW);

        String confirmedMethod = confirmed.get("method") instanceof String m ? m : payment.getMethod();
        Instant confirmedAt = parseInstant(confirmed.get("approvedAt"), now);
        Object confirmedKey = confirmed.get("paymentKey");

        payment.setPaymentKey(confirmedKey instanceof String k ? k : null);
        payment.setUserId(userId);
        payment.setMethod(confirmedMethod);
        payment.setStatus("DONE");
        payment.setConfirmedAt(confirmedAt);
        payment.setRawResponse(confirmed);
        payment.setFailReason(null);

        subscription.setStatus("active");
        subscription.setPlanCode(PLAN_CODE);
        subscription.setCurrentPeriodEnd(nextPeriodEnd);
        subscription.setGraceEndsAt(null);
        subscription.setCancelledAt(null);

        // Prisma $transaction([payment.update, subscription.update]); the Toss call stays outside the transaction.
        Payment[] updatedPayment = new Payment[1];
        Subscription[] updatedSubscription = new Subscription[1];
        tx.executeWithoutResult(status -> {
            updatedPayment[0] = payments.save(payment);
            updatedSubscription[0] = subscriptions.save(subscription);
        });

        Payment paid = updatedPayment[0];
        log.info("결제 승인 완료: {} ({})", paid.getOrderId(), paid.getAmount());

        String email = payment.getUser() != null ? payment.getUser().getEmail() : null;
        if (email != null && !email.isEmpty()) {
            sendReceiptAsync(email, paid, updatedSubscription[0]);
        }

        return toStatusResponse(updatedSubscription[0]);
    }

    private void sendReceiptAsync(String email, Payment paid, Subscription subscription) {
        PaymentReceiptSender sender = receiptSender.getIfAvailable();
        if (sender == null) {
            log.warn("영수증 메일 발송 생략: PaymentReceiptSender 구현이 없습니다 ({})", paid.getOrderId());
            return;
        }
        PaymentReceiptSender.PaymentReceipt receipt = new PaymentReceiptSender.PaymentReceipt(
                email, paid.getOrderId(), paid.getPaymentKey(), paid.getAmount(), paid.getMethod(),
                paid.getConfirmedAt() != null ? paid.getConfirmedAt() : now(), subscription.getCurrentPeriodEnd());
        // Fire-and-forget like `void emailService.sendPaymentReceipt(...).catch(...)`.
        CompletableFuture.runAsync(() -> {
            try {
                sender.sendPaymentReceipt(receipt);
            } catch (Exception e) {
                log.warn("영수증 메일 발송 실패: {} ({})", paid.getOrderId(),
                        e.getMessage() != null ? e.getMessage() : "unknown email error");
            }
        });
    }

    private static Instant parseInstant(Object value, Instant fallback) {
        if (value instanceof String s) {
            try {
                return OffsetDateTime.parse(s).toInstant();
            } catch (RuntimeException e) {
                try {
                    return Instant.parse(s);
                } catch (RuntimeException ignored) {
                    return fallback;
                }
            }
        }
        return fallback;
    }

    /**
     * KNOWN-DEFECT: no signature verification (TOSS_WEBHOOK_SECRET is never used), so anyone can mark a
     * payment CANCELED/FAILED by POSTing its orderId. Kept as in NestJS; fix in a separate PR.
     */
    public WebhookAck handleWebhook(Map<String, Object> body) {
        if (body == null) {
            return new WebhookAck(true);
        }
        String directOrderId = body.get("orderId") instanceof String s ? s : null;
        String nestedOrderId = body.get("data") instanceof Map<?, ?> data && data.get("orderId") instanceof String s
                ? s
                : null;
        String orderId = directOrderId != null ? directOrderId : nestedOrderId;
        if (orderId == null) {
            return new WebhookAck(true);
        }

        Payment payment = payments.findByOrderId(orderId).orElse(null);
        if (payment == null) {
            return new WebhookAck(true);
        }

        String status = body.get("status") instanceof String s
                ? s
                : body.get("eventType") instanceof String e ? e : "";
        String lower = status.toLowerCase();
        if (lower.contains("cancel")) {
            payment.setStatus("CANCELED");
            payment.setFailReason("Webhook cancel");
            payments.save(payment);
        } else if (lower.contains("fail")) {
            payment.setStatus("FAILED");
            payment.setFailReason("Webhook failure");
            payments.save(payment);
        }
        return new WebhookAck(true);
    }

    public SubscriptionStatusResponse getStatus(String userId) {
        return toStatusResponse(syncLifecycle(ensureSubscription(userId)));
    }

    public void cancelByUser(String userId) {
        Subscription subscription = subscriptions.findByUserId(userId).orElse(null);
        if (subscription == null) return;
        if (!"active".equals(subscription.getStatus()) && !"grace".equals(subscription.getStatus())) return;

        subscription.setCancelledAt(now());
        subscriptions.save(subscription);
        log.info("Subscription cancelled for user {}", userId);
    }

    public void resubscribeByUser(String userId) {
        Subscription subscription = subscriptions.findByUserId(userId).orElse(null);
        if (subscription == null || subscription.getCancelledAt() == null) return;
        if (!"active".equals(subscription.getStatus()) && !"grace".equals(subscription.getStatus())) return;

        subscription.setCancelledAt(null);
        subscriptions.save(subscription);
    }
}
