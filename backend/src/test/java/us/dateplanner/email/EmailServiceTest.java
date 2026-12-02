package us.dateplanner.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.env.MockEnvironment;
import us.dateplanner.common.ApiException;
import us.dateplanner.config.AppProperties;

class EmailServiceTest {

    JavaMailSender sender = mock(JavaMailSender.class);
    AppProperties props = mock(AppProperties.class);

    @BeforeEach
    void setUp() {
        when(sender.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
        when(props.email()).thenReturn(new AppProperties.Email("DatePlanner <no-reply@date-planner.us>", false, ""));
        when(props.frontendUrl()).thenReturn("https://front.example");
    }

    private MimeMessage sent() {
        ArgumentCaptor<MimeMessage> c = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(c.capture());
        return c.getValue();
    }

    private static String html(MimeMessage m) throws Exception {
        return (String) m.getContent();
    }

    @Test
    void verificationCodeMail() throws Exception {
        new EmailService(props, sender).sendVerificationCode("to@x.com", "123456");
        MimeMessage m = sent();
        assertThat(m.getSubject()).isEqualTo("[DatePlanner] 이메일 인증 안내");
        assertThat(m.getAllRecipients()[0].toString()).isEqualTo("to@x.com");
        assertThat(m.getFrom()[0].toString()).contains("no-reply@date-planner.us");
        String body = html(m);
        assertThat(body).contains("<strong>123456</strong>").contains("인증번호는 <strong>3분</strong> 동안 유효합니다.");
    }

    @Test
    void passwordResetMailLinksToFrontend() throws Exception {
        new EmailService(props, sender).sendPasswordReset("to@x.com", "tok");
        MimeMessage m = sent();
        assertThat(m.getSubject()).isEqualTo("[DatePlanner] 비밀번호 재설정 안내");
        assertThat(html(m)).contains("href=\"https://front.example/reset-password?token=tok\"")
                .contains("<strong>1시간</strong>");
    }

    @Test
    void 사용자_유래_값은_HTML로_이스케이프된다() throws Exception {
        String evil = "<img src=x onerror=alert(1)>\"'&";
        new EmailService(props, sender).sendWorkspaceInvite("to@x.com", evil,
                "https://front.example/j?a=1&b=\"><b>x</b>");
        String body = html(sent());
        assertThat(body).doesNotContain("<img src=x").doesNotContain("<b>x</b>");
        assertThat(body).contains("&lt;img src=x onerror=alert(1)&gt;&quot;&#39;&amp;")
                .contains("href=\"https://front.example/j?a=1&amp;b=&quot;&gt;&lt;b&gt;x&lt;/b&gt;\"");
    }

    @Test
    void 영수증의_외부_값도_이스케이프된다() throws Exception {
        new EmailService(props, sender).sendPaymentReceipt(new EmailService.PaymentReceipt(
                "to@x.com", "o<b>1", "pk\"><i>", 3900, "<u>CARD</u>", Instant.parse("2026-12-01T00:00:00Z"), null));
        String body = html(sent());
        assertThat(body).doesNotContain("o<b>1").doesNotContain("<i>").doesNotContain("<u>CARD</u>");
        assertThat(body).contains("o&lt;b&gt;1").contains("pk&quot;&gt;&lt;i&gt;");
    }

    @Test
    void oauthReminderListsProviders() throws Exception {
        new EmailService(props, sender).sendOauthAccountReminder("to@x.com", List.of("Google", "Kakao"));
        MimeMessage m = sent();
        assertThat(m.getSubject()).isEqualTo("[DatePlanner] 로그인 방법 안내");
        assertThat(html(m)).contains("<strong>Google, Kakao</strong>").contains("https://front.example/login");
    }

    @Test
    void workspaceInviteMail() throws Exception {
        new EmailService(props, sender).sendWorkspaceInvite("to@x.com", "우리", "https://front.example/invite/1");
        MimeMessage m = sent();
        assertThat(m.getSubject()).isEqualTo("[DatePlanner] 커플 플랜 초대");
        assertThat(html(m)).contains("<strong>우리</strong>").contains("https://front.example/invite/1");
    }

    @Test
    void receiptMailFormatsDatesAmountAndMethod() throws Exception {
        new EmailService(props, sender).sendPaymentReceipt(new EmailService.PaymentReceipt(
                "to@x.com", "ORD-1", "pk_1", 4900, "KAKAOPAY",
                Instant.parse("2026-03-05T14:07:09Z"), Instant.parse("2026-04-05T00:00:00Z")));
        MimeMessage m = sent();
        assertThat(m.getSubject()).isEqualTo("[DatePlanner] Receipt");
        String body = html(m);
        assertThat(body).contains("<div>March 5, 2026</div>").contains("Order ID: ORD-1")
                .contains("<div>Document: pk_1</div>").contains("Renews April 5, 2026")
                .contains("Paid at 2026. 03. 05. 14:07:09").contains("₩4,900").contains("KakaoPay")
                .contains("jaylenyu96@gmail.com");
    }

    @Test
    void unconfiguredTransportIs503() {
        assertThatThrownBy(() -> new EmailService(props, (JavaMailSender) null).sendVerificationCode("a@b.com", "1"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(e.getMessage()).isEqualTo("이메일 전송 설정이 완료되지 않았습니다.");
                });
    }

    @Test
    void sendFailureIs503() {
        doThrow(new MailSendException("boom")).when(sender).send(any(MimeMessage.class));
        assertThatThrownBy(() -> new EmailService(props, sender).sendVerificationCode("a@b.com", "1"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(e.getMessage()).isEqualTo("이메일 전송에 실패했습니다. 잠시 후 다시 시도해주세요.");
                });
    }

    @Test
    void transportRequiresHostUserAndPass() {
        when(props.email()).thenReturn(new AppProperties.Email("x", false, ""));
        MockEnvironment env = new MockEnvironment().withProperty("spring.mail.host", "smtp.x.com")
                .withProperty("spring.mail.username", "u");
        assertThatThrownBy(() -> new EmailService(props, env).sendVerificationCode("a@b.com", "1"))
                .hasMessage("이메일 전송 설정이 완료되지 않았습니다.");
    }
}
