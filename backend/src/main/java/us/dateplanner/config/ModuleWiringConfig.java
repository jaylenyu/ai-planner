package us.dateplanner.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import us.dateplanner.apibudget.ApiBudgetService;
import us.dateplanner.auth.UserSubscriptionCanceller;
import us.dateplanner.common.SubscriptionAccess;
import us.dateplanner.email.EmailService;
import us.dateplanner.payment.PaymentReceiptSender;
import us.dateplanner.payment.PaymentService;
import us.dateplanner.plan.ApiBudgetTracker;
import us.dateplanner.workspace.WorkspaceInviteMailer;

/**
 * 모듈 간 경계 인터페이스(각 모듈이 정의)를 실제 구현에 연결한다. 기본(fallback) 구현이 따로 있는 인터페이스는
 * {@link Primary} 로 이쪽이 항상 우선하도록 한다. 순환 의존을 피하려고 구현체는 ObjectProvider 로 지연 조회한다.
 */
@Configuration
public class ModuleWiringConfig {

    @Bean
    @Primary
    SubscriptionAccess subscriptionAccess(ObjectProvider<PaymentService> payments) {
        // 원본 payment.service.getStatus(userId).hasAccess (lifecycle sync 포함)
        return userId -> payments.getObject().getStatus(userId).hasAccess();
    }

    @Bean
    @Primary
    ApiBudgetTracker apiBudgetTracker(ObjectProvider<ApiBudgetService> budget) {
        return (userId, ip, userAgent, cost) -> budget.getObject().trackRequest(userId, ip, userAgent, cost);
    }

    @Bean
    @Primary
    WorkspaceInviteMailer workspaceInviteMailer(ObjectProvider<EmailService> email) {
        return (to, workspaceName, inviteUrl) -> email.getObject().sendWorkspaceInvite(to, workspaceName, inviteUrl);
    }

    @Bean
    PaymentReceiptSender paymentReceiptSender(ObjectProvider<EmailService> email) {
        return receipt -> email.getObject().sendPaymentReceipt(new EmailService.PaymentReceipt(
                receipt.to(),
                receipt.orderId(),
                receipt.paymentKey(),
                receipt.amount(),
                receipt.method(),
                receipt.paidAt(),
                receipt.currentPeriodEnd()));
    }

    @Bean
    UserSubscriptionCanceller userSubscriptionCanceller(ObjectProvider<PaymentService> payments) {
        return userId -> payments.getObject().cancelByUser(userId);
    }
}
