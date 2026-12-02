package us.dateplanner.payment;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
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
    private static final ObjectMapper WEBHOOK_MAPPER = new ObjectMapper();
    private static final Duration GRACE_PERIOD = Duration.ofDays(3);
    private static final Duration SUBSCRIPTION_WINDOW = Duration.ofDays(30);
    private static final Duration READY_REUSE_WINDOW = Duration.ofHours(1);
    private static final Duration READY_CAP_WINDOW = Duration.ofHours(24);
    static final int MAX_READY_PER_DAY = 10;
    private static final Duration WEBHOOK_MAX_SKEW = Duration.ofMinutes(5);
    static final String SIGNATURE_HEADER = "tosspayments-webhook-signature";
    static final String TRANSMISSION_TIME_HEADER = "tosspayments-webhook-transmission-time";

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

    /**
     * The fake "Toss approved" path is opt-in: only an explicit dev/test Spring profile enables it. With no profile
     * (the default, and what production runs) a missing TOSS_SECRET_KEY is an error, never a free approval.
     */
    private boolean isMockAllowed() {
        return List.of(env.getActiveProfiles()).stream().anyMatch(p -> p.equals("dev") || p.equals("test"));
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
        // Unguessable: the random UUID part (122 bits) replaces the old millisecond timestamp. Prefix and length
        // (4 + 12 + 1 + 32 = 49 <= Toss's 64) keep the old "sub_<userId>_<suffix>" shape.
        return "sub_" + safeId + "_" + UUID.randomUUID().toString().replace("-", "");
    }

    private Map<String, Object> confirmWithToss(ConfirmPaymentRequest dto) {
        String secret = tossSecretKey();
        if (secret.isEmpty()) {
            if (!isMockAllowed()) {
                throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "TOSS_SECRET_KEY가 설정되지 않았습니다.");
            }
            // dev/test profile without a key: pretend Toss approved.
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
        int amount = monthlyAmount();

        // Reuse a recent READY row instead of piling up a new one per call (same orderId, same amount).
        Instant now = now();
        Payment reusable = payments.findFirstByUserIdAndStatusAndAmountAndCreatedAtAfterOrderByCreatedAtDesc(
                userId, "READY", amount, now.minus(READY_REUSE_WINDOW)).orElse(null);
        if (reusable != null) {
            SubscriptionStatusResponse status = toStatusResponse(subscription);
            return new PreparePaymentResponse(
                    status.subscription(), status.hasAccess(), status.monthlyAmount(),
                    reusable.getOrderId(), userId, "DatePlanner 커플 플랜",
                    new PaymentSummary(reusable.getId(), reusable.getAmount(), reusable.getStatus(), reusable.getMethod()));
        }
        if (payments.countByUserIdAndStatusAndCreatedAtAfter(userId, "READY", now.minus(READY_CAP_WINDOW))
                >= MAX_READY_PER_DAY) {
            throw ApiException.tooManyRequests("결제 요청이 너무 많습니다. 잠시 후 다시 시도해 주세요.");
        }

        String orderId = createOrderId(userId);
        Payment payment = new Payment();
        payment.setUserId(userId);
        payment.setSubscriptionId(subscription.getId());
        payment.setOrderId(orderId);
        payment.setAmount(amount);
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
     * Toss webhook entry point (public endpoint). Forgery defense does not depend on the signature: whatever the
     * body claims, the state is re-read from Toss (GET /v1/payments/orders/{orderId}) and only that verified state
     * is applied after orderId/paymentKey/amount match our row, see {@link #handleWebhook(Map)}.
     *
     * <p>The signature (HMAC-SHA256 over "{rawBody}:{transmission-time}", base64 "v1:" values, 5 minute window) is
     * checked when TOSS_WEBHOOK_SECRET is set, but it is only observed by default: a mismatch logs
     * "webhook signature mismatch" and processing continues, because it is not confirmed that TOSS_WEBHOOK_SECRET
     * equals the key Toss signs with. Rollout: watch the logs; once "webhook signature verified" shows up for real
     * Toss events, set TOSS_WEBHOOK_STRICT=true (app.payment.toss.webhook-strict) to answer mismatches with 401.
     */
    public WebhookAck handleWebhook(String rawBody, String signatureHeader, String transmissionTime) {
        String webhookSecret = env.getProperty("TOSS_WEBHOOK_SECRET");
        if (webhookSecret != null && !webhookSecret.isBlank()) {
            if (verifyWebhookSignature(webhookSecret.trim(), rawBody, signatureHeader, transmissionTime)) {
                log.info("webhook signature verified");
            } else if (webhookStrict()) {
                log.warn("webhook signature mismatch (strict: rejected)");
                throw ApiException.unauthorized("웹훅 서명이 올바르지 않습니다.");
            } else {
                log.warn("webhook signature mismatch (not enforced, continuing with Toss lookup)");
            }
        }
        if (rawBody == null || rawBody.isBlank()) {
            return new WebhookAck(true);
        }
        Map<String, Object> body;
        try {
            body = WEBHOOK_MAPPER.readValue(rawBody, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return new WebhookAck(true);
        }
        return handleWebhook(body);
    }

    private boolean webhookStrict() {
        String v = env.getProperty("app.payment.toss.webhook-strict");
        if (v == null || v.isBlank()) {
            v = env.getProperty("TOSS_WEBHOOK_STRICT");
        }
        return v != null && Boolean.parseBoolean(v.trim());
    }

    boolean verifyWebhookSignature(String secret, String rawBody, String signatureHeader, String transmissionTime) {
        if (rawBody == null || signatureHeader == null || transmissionTime == null) {
            return false;
        }
        Instant sent;
        try {
            sent = OffsetDateTime.parse(transmissionTime.trim()).toInstant();
        } catch (RuntimeException e) {
            return false;
        }
        if (Duration.between(sent, clock.instant()).abs().compareTo(WEBHOOK_MAX_SKEW) > 0) {
            return false;
        }
        byte[] expected;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            expected = mac.doFinal((rawBody + ":" + transmissionTime.trim()).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            return false;
        }
        boolean match = false;
        for (String part : signatureHeader.split(",")) {
            String p = part.trim();
            if (!p.startsWith("v1:")) {
                continue;
            }
            try {
                byte[] candidate = Base64.getDecoder().decode(p.substring(3).trim());
                // no short-circuit: constant-time compare against every candidate
                match |= MessageDigest.isEqual(expected, candidate);
            } catch (IllegalArgumentException ignored) {
                // malformed base64 never matches
            }
        }
        return match;
    }

    /**
     * Applies a webhook payload that already passed the signature check (or has none to check). The payload is only
     * used to find the order: the status comes from Toss's own order lookup, which must agree on orderId, paymentKey
     * and amount with our row. Unknown orders and rows already CANCELED/FAILED are ignored (idempotent).
     */
    WebhookAck handleWebhook(Map<String, Object> body) {
        if (body == null) {
            return new WebhookAck(true);
        }
        Map<?, ?> data = body.get("data") instanceof Map<?, ?> d ? d : Map.of();
        String orderId = body.get("orderId") instanceof String s ? s : data.get("orderId") instanceof String s ? s : null;
        String claimedKey = body.get("paymentKey") instanceof String s ? s
                : data.get("paymentKey") instanceof String s ? s : null;
        if (orderId == null) {
            return new WebhookAck(true);
        }

        Payment payment = payments.findByOrderId(orderId).orElse(null);
        if (payment == null || "CANCELED".equals(payment.getStatus()) || "FAILED".equals(payment.getStatus())) {
            return new WebhookAck(true);
        }

        String secret = tossSecretKey();
        if (secret.isEmpty()) {
            log.warn("Toss webhook ignored: TOSS_SECRET_KEY is not set, cannot verify order {}", orderId);
            return new WebhookAck(true);
        }
        Map<String, Object> verified = toss.lookupByOrderId(secret, orderId).orElse(null);
        if (verified == null || !orderId.equals(verified.get("orderId"))) {
            return new WebhookAck(true);
        }
        Object verifiedKey = verified.get("paymentKey");
        if ((claimedKey != null && !claimedKey.equals(verifiedKey))
                || (payment.getPaymentKey() != null && !payment.getPaymentKey().equals(verifiedKey))) {
            log.warn("Toss webhook ignored: paymentKey mismatch for order {}", orderId);
            return new WebhookAck(true);
        }
        if (!(verified.get("totalAmount") instanceof Number total) || payment.getAmount() == null
                || total.doubleValue() != payment.getAmount().doubleValue()) {
            log.warn("Toss webhook ignored: amount mismatch for order {}", orderId);
            return new WebhookAck(true);
        }

        String verifiedStatus = verified.get("status") instanceof String s ? s : "";
        switch (verifiedStatus) {
            case "CANCELED", "PARTIAL_CANCELED" -> {
                payment.setStatus("CANCELED");
                payment.setFailReason("Webhook cancel");
                payments.save(payment);
            }
            case "ABORTED", "EXPIRED" -> {
                payment.setStatus("FAILED");
                payment.setFailReason("Webhook failure");
                payments.save(payment);
            }
            default -> {
                // DONE / IN_PROGRESS / ...: confirm() owns the success path, nothing to change here
            }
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
