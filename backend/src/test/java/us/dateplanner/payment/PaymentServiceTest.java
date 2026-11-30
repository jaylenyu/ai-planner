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
        assertThat(result.orderId()).isEqualTo("sub_user1_" + NOW.toEpochMilli());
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
    void confirm은_운영에서_토스_키가_없으면_500() {
        env.setProperty("NODE_ENV", "production");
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

    @Test
    void webhook은_cancel_fail_이벤트로_결제_상태만_바꾼다() {
        Payment p = readyPayment(subscription("inactive", null, null));
        when(payments.findByOrderId("order-1")).thenReturn(Optional.of(p));

        assertThat(service.handleWebhook(Map.of("orderId", "order-1", "status", "CANCELED")).received()).isTrue();
        assertThat(p.getStatus()).isEqualTo("CANCELED");
        assertThat(p.getFailReason()).isEqualTo("Webhook cancel");

        service.handleWebhook(Map.of("data", Map.of("orderId", "order-1"), "eventType", "PAYMENT_FAILED"));
        assertThat(p.getStatus()).isEqualTo("FAILED");
        assertThat(p.getFailReason()).isEqualTo("Webhook failure");
    }

    @Test
    void webhook은_알_수_없는_주문이거나_상태가_없으면_저장하지_않고_received만_반환한다() {
        when(payments.findByOrderId("nope")).thenReturn(Optional.empty());
        when(payments.findByOrderId("order-1"))
                .thenReturn(Optional.of(readyPayment(subscription("inactive", null, null))));

        assertThat(service.handleWebhook(Map.of()).received()).isTrue();
        assertThat(service.handleWebhook(Map.of("orderId", "nope", "status", "CANCELED")).received()).isTrue();
        assertThat(service.handleWebhook(Map.of("orderId", "order-1", "status", "DONE")).received()).isTrue();
        assertThat(service.handleWebhook(null).received()).isTrue();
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
