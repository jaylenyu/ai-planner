package us.dateplanner.payment;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import us.dateplanner.common.ApiException;
import us.dateplanner.common.GlobalExceptionHandler;
import us.dateplanner.config.AppProperties;
import us.dateplanner.config.WebConfig;
import us.dateplanner.entity.Role;
import us.dateplanner.entity.User;
import us.dateplanner.payment.PaymentDtos.ConfirmPaymentRequest;
import us.dateplanner.payment.PaymentDtos.PaymentSummary;
import us.dateplanner.payment.PaymentDtos.PreparePaymentResponse;
import us.dateplanner.payment.PaymentDtos.SubscriptionDto;
import us.dateplanner.payment.PaymentDtos.SubscriptionStatusResponse;
import us.dateplanner.payment.PaymentDtos.WebhookAck;
import us.dateplanner.repository.UserRepository;
import us.dateplanner.security.JwtService;
import us.dateplanner.security.SecurityConfig;

/** Contract test for /api/payment/{prepare,confirm,webhook} and /api/subscription/*. */
@WebMvcTest(controllers = {PaymentController.class, SubscriptionController.class})
@Import({SecurityConfig.class, WebConfig.class, GlobalExceptionHandler.class, JwtService.class})
@EnableConfigurationProperties(AppProperties.class)
@TestPropertySource(properties = {
    "app.jwt.secret=test-secret-test-secret-test-secret-123456",
    "app.jwt.expires-in=15m",
    "app.cors-origin=http://localhost:3000",
})
class PaymentControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockitoBean UserRepository users;
    @MockitoBean PaymentService paymentService;

    static final Instant T = Instant.parse("2026-04-16T00:00:00Z");

    @BeforeEach
    void stubUser() {
        User u = new User();
        u.setId("u1");
        u.setEmail("a@b.c");
        u.setNickname("nick");
        u.setRole(Role.USER);
        u.setIsSuspended(false);
        when(users.findById(anyString())).thenReturn(Optional.empty());
        when(users.findById("u1")).thenReturn(Optional.of(u));
    }

    String bearer() {
        return "Bearer " + jwt.issueAccessToken(Map.of("email", "a@b.c", "role", "USER"), "u1");
    }

    SubscriptionDto sub(String status) {
        return new SubscriptionDto("sub-1", "u1", "couple_monthly", status, T.plusSeconds(86400), null, null, T, T);
    }

    @Test
    void 인증이_필요한_엔드포인트는_토큰_없이_401() throws Exception {
        mvc.perform(post("/api/payment/prepare")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/payment/confirm").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/subscription/status")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/subscription/cancel")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/subscription/resubscribe")).andExpect(status().isUnauthorized());
    }

    @Test
    void prepare는_구독_정보와_주문_정보를_평탄하게_반환한다() throws Exception {
        when(paymentService.prepare("u1")).thenReturn(new PreparePaymentResponse(
                sub("inactive"), false, 3900, "sub_u1_1", "u1", "DatePlanner 커플 플랜",
                new PaymentSummary("pay-1", 3900, "READY", "TOSSPAY")));

        mvc.perform(post("/api/payment/prepare").header("Authorization", bearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.subscription.id").value("sub-1"))
                .andExpect(jsonPath("$.subscription.status").value("inactive"))
                .andExpect(jsonPath("$.subscription.currentPeriodEnd").value("2026-04-17T00:00:00.000Z"))
                .andExpect(jsonPath("$.subscription.graceEndsAt").value((Object) null))
                .andExpect(jsonPath("$.subscription.createdAt").value("2026-04-16T00:00:00.000Z"))
                .andExpect(jsonPath("$.hasAccess").value(false))
                .andExpect(jsonPath("$.monthlyAmount").value(3900))
                .andExpect(jsonPath("$.orderId").value("sub_u1_1"))
                .andExpect(jsonPath("$.customerKey").value("u1"))
                .andExpect(jsonPath("$.orderName").value("DatePlanner 커플 플랜"))
                .andExpect(jsonPath("$.payment.id").value("pay-1"))
                .andExpect(jsonPath("$.payment.amount").value(3900))
                .andExpect(jsonPath("$.payment.status").value("READY"))
                .andExpect(jsonPath("$.payment.method").value("TOSSPAY"));
    }

    @Test
    void confirm은_JWT_사용자_id와_본문을_서비스에_넘긴다() throws Exception {
        when(paymentService.confirm(eq("u1"), any())).thenReturn(new SubscriptionStatusResponse(sub("active"), true, 3900));

        mvc.perform(post("/api/payment/confirm").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentKey\":\"pk\",\"orderId\":\"o-1\",\"amount\":3900}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.subscription.status").value("active"))
                .andExpect(jsonPath("$.hasAccess").value(true));

        ArgumentCaptor<ConfirmPaymentRequest> req = ArgumentCaptor.forClass(ConfirmPaymentRequest.class);
        verify(paymentService).confirm(eq("u1"), req.capture());
        org.assertj.core.api.Assertions.assertThat(req.getValue())
                .isEqualTo(new ConfirmPaymentRequest("pk", "o-1", 3900.0));
    }

    @Test
    void confirm_검증_실패는_class_validator_메시지_배열로_400() throws Exception {
        mvc.perform(post("/api/payment/confirm").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"o-1\",\"amount\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.statusCode").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message", org.hamcrest.Matchers.containsInAnyOrder(
                        "paymentKey must be a string", "amount must not be less than 1")));
    }

    @Test
    void confirm은_알_수_없는_필드를_400으로_거부한다() throws Exception {
        mvc.perform(post("/api/payment/confirm").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentKey\":\"pk\",\"orderId\":\"o\",\"amount\":1,\"extra\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("property extra should not exist"));
    }

    @Test
    void 서비스의_도메인_예외는_Nest_형태로_렌더링된다() throws Exception {
        when(paymentService.confirm(eq("u1"), any())).thenThrow(ApiException.notFound("결제 정보를 찾을 수 없습니다."));

        mvc.perform(post("/api/payment/confirm").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentKey\":\"pk\",\"orderId\":\"o-1\",\"amount\":3900}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.statusCode").value(404))
                .andExpect(jsonPath("$.message").value("결제 정보를 찾을 수 없습니다."))
                .andExpect(jsonPath("$.error").value("Not Found"));
    }

    @Test
    void webhook은_인증_없이_접근_가능하고_received를_반환한다() throws Exception {
        when(paymentService.handleWebhook(any(String.class), any(), any())).thenReturn(new WebhookAck(true));

        mvc.perform(post("/api/payment/webhook").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"o-1\",\"status\":\"CANCELED\",\"anything\":[1,2]}"))
                .andExpect(status().isCreated())
                .andExpect(content().json("{\"received\":true}", true));

        // body may be empty too (Nest bound it to {})
        mvc.perform(post("/api/payment/webhook")).andExpect(status().isCreated());
    }

    @Test
    void subscription_status와_cancel_resubscribe() throws Exception {
        when(paymentService.getStatus("u1")).thenReturn(new SubscriptionStatusResponse(sub("grace"), true, 3900));

        mvc.perform(get("/api/subscription/status").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscription.status").value("grace"))
                .andExpect(jsonPath("$.hasAccess").value(true))
                .andExpect(jsonPath("$.monthlyAmount").value(3900));

        mvc.perform(delete("/api/subscription/cancel").header("Authorization", bearer()))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/subscription/resubscribe").header("Authorization", bearer()))
                .andExpect(status().isNoContent());
        verify(paymentService).cancelByUser("u1");
        verify(paymentService).resubscribeByUser("u1");
    }
}
