package us.dateplanner.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.support.TransactionOperations;
import us.dateplanner.common.ApiException;
import us.dateplanner.config.AppProperties;
import us.dateplanner.entity.Payment;
import us.dateplanner.entity.Subscription;
import us.dateplanner.entity.User;
import us.dateplanner.payment.PaymentDtos.ConfirmPaymentRequest;
import us.dateplanner.payment.PaymentDtos.PreparePaymentResponse;
import us.dateplanner.payment.PaymentDtos.SubscriptionStatusResponse;
import us.dateplanner.repository.PaymentRepository;
import us.dateplanner.repository.SubscriptionRepository;

/** Port of backend/src/modules/payment/payment.service.spec.ts (3 cases) plus the branches it never covered. */
class PaymentServiceTest {

    static final Instant NOW = Instant.parse("2026-04-16T00:00:00Z");

    PaymentRepository payments = mock(PaymentRepository.class);
    SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
    TossPaymentsClient toss = mock(TossPaymentsClient.class);
    PaymentReceiptSender receipts = mock(PaymentReceiptSender.class);
    @SuppressWarnings("unchecked")
    ObjectProvider<PaymentReceiptSender> receiptProvider = mock(ObjectProvider.class);
    MockEnvironment env = new MockEnvironment();
    String tossKey = "";
    PaymentService service;

    @BeforeEach
    void setUp() {
        env.setActiveProfiles("test"); // the keyless Toss mock is dev/test only
        when(receiptProvider.getIfAvailable()).thenReturn(receipts);
        when(payments.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));
        when(subscriptions.save(any(Subscription.class))).thenAnswer(i -> i.getArgument(0));
        service = newService();
    }

    PaymentService newService() {
        AppProperties props = new AppProperties(null, null, null, null, 30, null, null, null, null, null,
                tossKey, 500, 1.5, true, null, null, null, null, null, null);
        return new PaymentService(payments, subscriptions, toss, receiptProvider,
                TransactionOperations.withoutTransaction(), props, env,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    Subscription subscription(String status, Instant periodEnd, Instant graceEnds) {
        Subscription s = new Subscription();
        s.setId("sub-1");
        s.setUserId("user-1");
        s.setPlanCode("couple_monthly");
        s.setStatus(status);
        s.setCurrentPeriodEnd(periodEnd);
        s.setGraceEndsAt(graceEnds);
        s.setCreatedAt(Instant.parse("2026-04-16T00:00:00Z"));
        s.setUpdatedAt(Instant.parse("2026-04-16T00:00:00Z"));
        return s;
    }

    Payment readyPayment(Subscription sub) {
        User user = new User();
        user.setId("user-1");
        user.setEmail("jaylenyu96@gmail.com");
        Payment p = new Payment();
        p.setId("pay-1");
        p.setSubscriptionId("sub-1");
        p.setSubscription(sub);
        p.setUserId("user-1");
        p.setUser(user);
        p.setOrderId("order-1");
        p.setAmount(3900);
        p.setMethod("TOSSPAY");
        p.setStatus("READY");
        return p;
    }

    ConfirmPaymentRequest confirmRequest() {
        return new ConfirmPaymentRequest("pk_test", "order-1", 3900.0);
    }

    // ---- ported from payment.service.spec.ts ----

    @Test
    void prepare는_구독_준비_정보와_주문번호를_반환한다() {
        when(subscriptions.findByUserId("user-1")).thenReturn(Optional.of(subscription("inactive", null, null)));
        when(payments.save(any(Payment.class))).thenAnswer(i -> {
            Payment p = i.getArgument(0);
            p.setId("pay-1");
            return p;
        });

        PreparePaymentResponse result = service.prepare("user-1");

        assertThat(result.customerKey()).isEqualTo("user-1");
        assertThat(result.orderId()).startsWith("sub_");
        assertThat(result.orderId()).matches("sub_user1_[0-9a-f]{32}");
        assertThat(result.payment().amount()).isEqualTo(3900);
        assertThat(result.payment().status()).isEqualTo("READY");
        assertThat(result.orderName()).isEqualTo("DatePlanner 커플 플랜");
    }

    @Test
    void confirm은_mock_모드에서_구독을_active로_전환한다() {
        Subscription sub = subscription("inactive", null, null);
        when(payments.findDetailedByOrderId("order-1")).thenReturn(Optional.of(readyPayment(sub)));

        SubscriptionStatusResponse result = service.confirm("user-1", confirmRequest());

        assertThat(result.subscription().status()).isEqualTo("active");
        assertThat(result.subscription().currentPeriodEnd()).isEqualTo(NOW.plusSeconds(30 * 86400L));
        assertThat(result.hasAccess()).isTrue();
        verify(toss, never()).confirm(anyString(), anyString(), anyString(), any());

        ArgumentCaptor<PaymentReceiptSender.PaymentReceipt> receipt =
                ArgumentCaptor.forClass(PaymentReceiptSender.PaymentReceipt.class);
        try {
            verify(receipts, timeout(2000)).sendPaymentReceipt(receipt.capture());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        assertThat(receipt.getValue().to()).isEqualTo("jaylenyu96@gmail.com");
        assertThat(receipt.getValue().orderId()).isEqualTo("order-1");
        assertThat(receipt.getValue().amount()).isEqualTo(3900);

        ArgumentCaptor<Payment> saved = ArgumentCaptor.forClass(Payment.class);
        verify(payments).save(saved.capture());
        assertThat(saved.getValue().getId()).isEqualTo("pay-1");
        assertThat(saved.getValue().getStatus()).isEqualTo("DONE");
        assertThat(saved.getValue().getPaymentKey()).isEqualTo("pk_test");
        assertThat(saved.getValue().getRawResponse()).containsEntry("status", "DONE");
    }

    @Test
    void getStatus는_만료된_active_구독을_grace로_전환한다() {
        when(subscriptions.findByUserId("user-1")).thenReturn(Optional.of(
                subscription("active", Instant.parse("2020-01-01T00:00:00Z"), null)));

        SubscriptionStatusResponse result = service.getStatus("user-1");

        assertThat(result.subscription().status()).isEqualTo("grace");
        assertThat(result.subscription().graceEndsAt()).isEqualTo(NOW.plusSeconds(3 * 86400L));
        assertThat(result.hasAccess()).isTrue();
    }

    // ---- branches the original spec did not cover ----

    @Test
    void getStatus는_grace_기간이_끝나면_expired로_전환한다() {
        when(subscriptions.findByUserId("user-1")).thenReturn(Optional.of(
                subscription("grace", Instant.parse("2020-01-01T00:00:00Z"), Instant.parse("2020-01-04T00:00:00Z"))));

        SubscriptionStatusResponse result = service.getStatus("user-1");

        assertThat(result.subscription().status()).isEqualTo("expired");
        assertThat(result.hasAccess()).isFalse();
    }

    @Test
    void getStatus는_구독이_없으면_inactive로_생성한다() {
        when(subscriptions.findByUserId("user-1")).thenReturn(Optional.empty());
        when(subscriptions.saveAndFlush(any(Subscription.class))).thenAnswer(i -> i.getArgument(0));

        SubscriptionStatusResponse result = service.getStatus("user-1");

        assertThat(result.subscription().status()).isEqualTo("inactive");
        assertThat(result.subscription().planCode()).isEqualTo("couple_monthly");
        assertThat(result.hasAccess()).isFalse();
    }

    @Test
    void confirm은_타인의_주문이면_404() {
        Subscription other = subscription("inactive", null, null);
        other.setUserId("someone-else");
        when(payments.findDetailedByOrderId("order-1")).thenReturn(Optional.of(readyPayment(other)));

        assertThatThrownBy(() -> service.confirm("user-1", confirmRequest()))
                .isInstanceOf(ApiException.class)
                .hasMessage("결제 정보를 찾을 수 없습니다.");
    }

    @Test
    void confirm은_주문이_없으면_404() {
        when(payments.findDetailedByOrderId("order-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.confirm("user-1", confirmRequest()))
                .isInstanceOf(ApiException.class)
                .hasMessage("결제 정보를 찾을 수 없습니다.");
    }

    @Test
    void confirm은_금액이_다르면_400() {
        when(payments.findDetailedByOrderId("order-1"))
                .thenReturn(Optional.of(readyPayment(subscription("inactive", null, null))));

        assertThatThrownBy(() -> service.confirm("user-1", new ConfirmPaymentRequest("pk", "order-1", 1000.0)))
                .isInstanceOf(ApiException.class)
                .hasMessage("결제 금액이 일치하지 않습니다.");
    }

    @Test
    void confirm은_이미_승인된_같은_paymentKey면_토스를_다시_호출하지_않는다() {
        Subscription sub = subscription("active", NOW.plusSeconds(1000), null);
        Payment done = readyPayment(sub);
        done.setStatus("DONE");
        done.setPaymentKey("pk_test");
        when(payments.findDetailedByOrderId("order-1")).thenReturn(Optional.of(done));
        when(subscriptions.findByUserId("user-1")).thenReturn(Optional.of(sub));

        SubscriptionStatusResponse result = service.confirm("user-1", confirmRequest());

        assertThat(result.subscription().status()).isEqualTo("active");
        verify(payments, never()).save(any());
        verify(toss, never()).confirm(anyString(), anyString(), anyString(), any());
    }

    @Test
    void confirm은_남은_기간이_있으면_기존_만료일에_30일을_더한다() {
        Instant end = NOW.plusSeconds(10 * 86400L);
        when(payments.findDetailedByOrderId("order-1"))
                .thenReturn(Optional.of(readyPayment(subscription("active", end, null))));

        SubscriptionStatusResponse result = service.confirm("user-1", confirmRequest());

        assertThat(result.subscription().currentPeriodEnd()).isEqualTo(end.plusSeconds(30 * 86400L));
    }

    @Test
    void confirm은_토스_키가_있으면_토스_응답으로_저장한다() {
        tossKey = " sk_live ";
        service = newService();
        when(payments.findDetailedByOrderId("order-1"))
                .thenReturn(Optional.of(readyPayment(subscription("inactive", null, null))));
        when(toss.confirm("sk_live", "pk_test", "order-1", 3900L)).thenReturn(Map.of(
                "paymentKey", "pk_toss", "orderId", "order-1", "method", "카드",
                "approvedAt", "2026-04-16T09:00:00+09:00"));

        service.confirm("user-1", confirmRequest());

        ArgumentCaptor<Payment> saved = ArgumentCaptor.forClass(Payment.class);
        verify(payments).save(saved.capture());
        assertThat(saved.getValue().getPaymentKey()).isEqualTo("pk_toss");
        assertThat(saved.getValue().getMethod()).isEqualTo("카드");
        assertThat(saved.getValue().getConfirmedAt()).isEqualTo(Instant.parse("2026-04-16T00:00:00Z"));
    }

    @Test
    void confirm은_dev_test_프로파일이_아니면_토스_키가_없을_때_승인하지_않는다() {
        env.setActiveProfiles(); // no profile = the default (and production): no mock approvals
        when(payments.findDetailedByOrderId("order-1"))
                .thenReturn(Optional.of(readyPayment(subscription("inactive", null, null))));

        assertThatThrownBy(() -> service.confirm("user-1", confirmRequest()))
                .isInstanceOf(ApiException.class)
                .hasMessage("TOSS_SECRET_KEY가 설정되지 않았습니다.");
        verify(payments, never()).save(any());
    }

    @Test
    void 영수증_메일이_실패해도_confirm은_성공한다() throws Exception {
        org.mockito.Mockito.doThrow(new RuntimeException("smtp down")).when(receipts).sendPaymentReceipt(any());
        when(payments.findDetailedByOrderId("order-1"))
                .thenReturn(Optional.of(readyPayment(subscription("inactive", null, null))));

        SubscriptionStatusResponse result = service.confirm("user-1", confirmRequest());

        assertThat(result.subscription().status()).isEqualTo("active");
        verify(receipts, timeout(2000)).sendPaymentReceipt(any());
    }

    @Test
    void monthlyAmount는_환경변수로_덮어쓰되_잘못된_값은_기본값() {
        assertThat(service.monthlyAmount()).isEqualTo(3900);
        env.setProperty("SUBSCRIPTION_MONTHLY_AMOUNT", "4900.4");
        assertThat(service.monthlyAmount()).isEqualTo(4900);
        env.setProperty("SUBSCRIPTION_MONTHLY_AMOUNT", "abc");
        assertThat(service.monthlyAmount()).isEqualTo(3900);
        env.setProperty("SUBSCRIPTION_MONTHLY_AMOUNT", "-5");
        assertThat(service.monthlyAmount()).isEqualTo(3900);
    }

    // ---- webhook ----

    Map<String, Object> tossOrder(String status, int amount, String key) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("orderId", "order-1");
        m.put("paymentKey", key);
        m.put("status", status);
        m.put("totalAmount", amount);
        return m;
    }

    @Test
    void webhook은_토스_조회_결과가_CANCELED일_때만_취소로_반영한다() {
        tossKey = "sk_live";
        service = newService();
        Payment p = readyPayment(subscription("inactive", null, null));
        p.setPaymentKey("pk_real");
        p.setStatus("DONE");
        when(payments.findByOrderId("order-1")).thenReturn(Optional.of(p));
        when(toss.lookupByOrderId("sk_live", "order-1")).thenReturn(Optional.of(tossOrder("CANCELED", 3900, "pk_real")));

        // the body may claim anything; the Toss lookup decides
        assertThat(service.handleWebhook(Map.of("data", Map.of("orderId", "order-1", "paymentKey", "pk_real"),
                "eventType", "PAYMENT_STATUS_CHANGED")).received()).isTrue();
        assertThat(p.getStatus()).isEqualTo("CANCELED");
        assertThat(p.getFailReason()).isEqualTo("Webhook cancel");
    }

    @Test
    void webhook은_ABORTED_조회_결과를_FAILED로_반영한다() {
        tossKey = "sk_live";
        service = newService();
        Payment p = readyPayment(subscription("inactive", null, null));
        when(payments.findByOrderId("order-1")).thenReturn(Optional.of(p));
        when(toss.lookupByOrderId("sk_live", "order-1")).thenReturn(Optional.of(tossOrder("ABORTED", 3900, "pk")));

        service.handleWebhook(Map.of("orderId", "order-1"));

        assertThat(p.getStatus()).isEqualTo("FAILED");
        assertThat(p.getFailReason()).isEqualTo("Webhook failure");
    }

    @Test
    void 위조된_webhook은_토스_조회가_DONE이면_상태를_바꾸지_않는다() {
        tossKey = "sk_live";
        service = newService();
        Payment p = readyPayment(subscription("active", NOW.plusSeconds(100), null));
        p.setStatus("DONE");
        p.setPaymentKey("pk_real");
        when(payments.findByOrderId("order-1")).thenReturn(Optional.of(p));
        when(toss.lookupByOrderId("sk_live", "order-1")).thenReturn(Optional.of(tossOrder("DONE", 3900, "pk_real")));

        service.handleWebhook(Map.of("orderId", "order-1", "status", "CANCELED", "eventType", "PAYMENT_CANCELED"));

        assertThat(p.getStatus()).isEqualTo("DONE");
        verify(payments, never()).save(any());
    }

    @Test
    void webhook은_조회_결과와_paymentKey_금액_orderId가_다르면_무시한다() {
        tossKey = "sk_live";
        service = newService();
        Payment p = readyPayment(subscription("inactive", null, null));
        p.setStatus("DONE");
        p.setPaymentKey("pk_real");
        when(payments.findByOrderId("order-1")).thenReturn(Optional.of(p));

        when(toss.lookupByOrderId("sk_live", "order-1")).thenReturn(Optional.of(tossOrder("CANCELED", 3900, "pk_other")));
        service.handleWebhook(Map.of("orderId", "order-1"));
        when(toss.lookupByOrderId("sk_live", "order-1")).thenReturn(Optional.of(tossOrder("CANCELED", 100, "pk_real")));
        service.handleWebhook(Map.of("orderId", "order-1"));
        Map<String, Object> otherOrder = tossOrder("CANCELED", 3900, "pk_real");
        otherOrder.put("orderId", "order-2");
        when(toss.lookupByOrderId("sk_live", "order-1")).thenReturn(Optional.of(otherOrder));
        service.handleWebhook(Map.of("orderId", "order-1"));
        // claimed paymentKey in the payload disagrees with Toss
        when(toss.lookupByOrderId("sk_live", "order-1")).thenReturn(Optional.of(tossOrder("CANCELED", 3900, "pk_real")));
        service.handleWebhook(Map.of("orderId", "order-1", "paymentKey", "pk_forged"));

        assertThat(p.getStatus()).isEqualTo("DONE");
        verify(payments, never()).save(any());
    }

    @Test
    void webhook은_알_수_없는_주문_이미_최종_상태_키_없음이면_토스를_부르지_않고_무시한다() {
        tossKey = "sk_live";
        service = newService();
        when(payments.findByOrderId("nope")).thenReturn(Optional.empty());
        Payment canceled = readyPayment(subscription("inactive", null, null));
        canceled.setStatus("CANCELED");
        when(payments.findByOrderId("order-1")).thenReturn(Optional.of(canceled));

        assertThat(service.handleWebhook(Map.of()).received()).isTrue();
        assertThat(service.handleWebhook(Map.of("orderId", "nope", "status", "CANCELED")).received()).isTrue();
        assertThat(service.handleWebhook(Map.of("orderId", "order-1", "status", "CANCELED")).received()).isTrue();
        assertThat(service.handleWebhook((Map<String, Object>) null).received()).isTrue();
        org.mockito.Mockito.verifyNoInteractions(toss);
        verify(payments, never()).save(any());

        // without TOSS_SECRET_KEY nothing can be verified, so an open payment is left alone too
        tossKey = "";
        service = newService();
        Payment ready = readyPayment(subscription("inactive", null, null));
        when(payments.findByOrderId("order-1")).thenReturn(Optional.of(ready));
        service.handleWebhook(Map.of("orderId", "order-1", "status", "CANCELED"));
        assertThat(ready.getStatus()).isEqualTo("READY");
        org.mockito.Mockito.verifyNoInteractions(toss);
    }

    static String sign(String secret, String body, String time) throws Exception {
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(
                secret.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256"));
        return java.util.Base64.getEncoder().encodeToString(
                mac.doFinal((body + ":" + time).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Test
    void 웹훅_서명_불일치는_기본_로그만_strict면_401() throws Exception {
        tossKey = "sk_live";
        env.setProperty("TOSS_WEBHOOK_SECRET", "whsec");
        service = newService();
        Payment p = readyPayment(subscription("inactive", null, null));
        when(payments.findByOrderId("order-1")).thenReturn(Optional.of(p));
        when(toss.lookupByOrderId("sk_live", "order-1")).thenReturn(Optional.of(tossOrder("CANCELED", 3900, "pk")));
        String body = "{\"eventType\":\"PAYMENT_STATUS_CHANGED\",\"data\":{\"orderId\":\"order-1\"}}";
        String time = "2026-04-16T00:01:00+00:00"; // 60s after the fixed clock
        String good = "v1:" + sign("whsec", body, time);

        // default (not strict): a bad signature only logs; the Toss lookup still decides
        service.handleWebhook(body, null, null);
        assertThat(p.getStatus()).isEqualTo("CANCELED"); // lookup said CANCELED, applied despite the missing signature
        p.setStatus("READY");
        service.handleWebhook(body, "v1:" + sign("other", body, time), time);
        assertThat(p.getStatus()).isEqualTo("CANCELED");
        p.setStatus("READY");

        // strict: missing / wrong / stale / tampered body => 401 and nothing happens
        env.setProperty("TOSS_WEBHOOK_STRICT", "true");
        assertThatThrownBy(() -> service.handleWebhook(body, null, null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.handleWebhook(body, "v1:" + sign("other", body, time), time))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.handleWebhook(body + " ", good, time)).isInstanceOf(ApiException.class);
        String stale = "2026-04-15T23:00:00+00:00";
        assertThatThrownBy(() -> service.handleWebhook(body, "v1:" + sign("whsec", body, stale), stale))
                .isInstanceOf(ApiException.class);
        assertThat(p.getStatus()).isEqualTo("READY");

        // valid signature (second of several v1 values) => processed through the Toss lookup
        assertThat(service.handleWebhook(body, "v1:AAAA, " + good, time).received()).isTrue();
        assertThat(p.getStatus()).isEqualTo("CANCELED");
    }

    @Test
    void 웹훅_본문이_JSON이_아니거나_비어_있으면_received만_반환한다() {
        assertThat(service.handleWebhook("not json", null, null).received()).isTrue();
        assertThat(service.handleWebhook(null, null, null).received()).isTrue();
        verify(payments, never()).save(any());
    }

    // ---- prepare limits ----

    @Test
    void prepare는_최근_READY가_있으면_재사용하고_새로_만들지_않는다() {
        when(subscriptions.findByUserId("user-1")).thenReturn(Optional.of(subscription("inactive", null, null)));
        Payment open = readyPayment(subscription("inactive", null, null));
        when(payments.findFirstByUserIdAndStatusAndAmountAndCreatedAtAfterOrderByCreatedAtDesc(
                org.mockito.ArgumentMatchers.eq("user-1"), org.mockito.ArgumentMatchers.eq("READY"),
                org.mockito.ArgumentMatchers.eq(3900), any())).thenReturn(Optional.of(open));

        PreparePaymentResponse result = service.prepare("user-1");

        assertThat(result.orderId()).isEqualTo("order-1");
        assertThat(result.payment().status()).isEqualTo("READY");
        verify(payments, never()).save(any());
    }

    @Test
    void prepare는_24시간_READY_상한을_넘으면_429() {
        when(subscriptions.findByUserId("user-1")).thenReturn(Optional.of(subscription("inactive", null, null)));
        when(payments.countByUserIdAndStatusAndCreatedAtAfter(
                org.mockito.ArgumentMatchers.eq("user-1"), org.mockito.ArgumentMatchers.eq("READY"), any()))
                .thenReturn((long) PaymentService.MAX_READY_PER_DAY);

        assertThatThrownBy(() -> service.prepare("user-1"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus().value()).isEqualTo(429));
        verify(payments, never()).save(any());
    }

    @Test
    void cancel과_resubscribe는_active_grace에서만_동작한다() {
        Subscription active = subscription("active", NOW.plusSeconds(100), null);
        when(subscriptions.findByUserId("user-1")).thenReturn(Optional.of(active));

        service.cancelByUser("user-1");
        assertThat(active.getCancelledAt()).isEqualTo(NOW);

        service.resubscribeByUser("user-1");
        assertThat(active.getCancelledAt()).isNull();

        Subscription expired = subscription("expired", null, null);
        when(subscriptions.findByUserId("user-2")).thenReturn(Optional.of(expired));
        service.cancelByUser("user-2");
        assertThat(expired.getCancelledAt()).isNull();
    }
}
