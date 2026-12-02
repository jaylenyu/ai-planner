package us.dateplanner.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import us.dateplanner.common.ApiException;
import us.dateplanner.email.EmailService;
import us.dateplanner.shared.captcha.TurnstileService;

class EmailVerificationServiceTest {

    TurnstileService turnstile = mock(TurnstileService.class);
    EmailService email = mock(EmailService.class);

    private String sentCode() {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(email).sendVerificationCode(anyString(), code.capture());
        return code.getValue();
    }

    @Test
    void redisFlowStoresCodeWithTtlsAndSendsMail() {
        FakeRedis r = new FakeRedis(true);
        EmailVerificationService s = new EmailVerificationService(r.mock, turnstile, email);

        s.requestCode("  User@Example.com ", "cap", "1.2.3.4");

        verify(turnstile).verify("cap", "1.2.3.4");
        String code = sentCode();
        assertThat(code).matches("\\d{6}");
        assertThat(r.data.get("email_verify:code:user@example.com")).isEqualTo(code);
        assertThat(r.ttls.get("email_verify:code:user@example.com")).isEqualTo(180);
        assertThat(r.ttls.get("email_verify:resend:user@example.com")).isEqualTo(60);
    }

    @Test
    void resendWithinCooldownIs429WithRemainingSecondsAndMessageOnlyBody() {
        FakeRedis r = new FakeRedis(true);
        EmailVerificationService s = new EmailVerificationService(r.mock, turnstile, email);
        s.requestCode("a@b.com", "", null);

        assertThatThrownBy(() -> s.requestCode("a@b.com", "", null))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                    assertThat(e.getMessage()).isEqualTo("인증코드 재전송은 60초 후에 가능합니다.");
                    assertThat(e.isMessageOnly()).isTrue();
                });
    }

    @Test
    void mailFailureRollsBackRedisKeys() {
        FakeRedis r = new FakeRedis(true);
        EmailVerificationService s = new EmailVerificationService(r.mock, turnstile, email);
        doThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "x")).when(email).sendVerificationCode(anyString(), anyString());

        assertThatThrownBy(() -> s.requestCode("a@b.com", "", null)).isInstanceOf(ApiException.class);
        assertThat(r.data).isEmpty();
    }

    @Test
    void verifyCodeSuccessSetsPassedMarkerAndClearsCode() {
        FakeRedis r = new FakeRedis(true);
        EmailVerificationService s = new EmailVerificationService(r.mock, turnstile, email);
        s.requestCode("a@b.com", "", null);
        String code = sentCode();

        s.verifyCode("A@b.com", code);

        assertThat(r.data).doesNotContainKey("email_verify:code:a@b.com");
        assertThat(r.data).containsEntry("email_verify:passed:a@b.com", "1");
        assertThat(r.ttls.get("email_verify:passed:a@b.com")).isEqualTo(600);

        s.assertVerified("a@b.com"); // consumes the marker
        assertThatThrownBy(() -> s.assertVerified("a@b.com"))
                .hasMessage("이메일 인증이 필요합니다.");
    }

    @Test
    void wrongCodeCountsDownAndLocksAfterFiveAttempts() {
        FakeRedis r = new FakeRedis(true);
        EmailVerificationService s = new EmailVerificationService(r.mock, turnstile, email);
        s.requestCode("a@b.com", "", null);
        String right = sentCode();
        String wrong = right.equals("111111") ? "222222" : "111111";

        for (int left = 4; left >= 1; left--) {
            int n = left;
            assertThatThrownBy(() -> s.verifyCode("a@b.com", wrong))
                    .hasMessage("인증코드가 올바르지 않습니다. (" + n + "회 남음)");
        }
        assertThatThrownBy(() -> s.verifyCode("a@b.com", wrong))
                .hasMessage("인증 시도 횟수가 초과되었습니다. 인증코드를 다시 요청해주세요.");
        // even the right code is refused once attempts are exhausted
        assertThatThrownBy(() -> s.verifyCode("a@b.com", right))
                .hasMessage("인증 시도 횟수가 초과되었습니다. 인증코드를 다시 요청해주세요.");
        assertThat(r.ttls.get("email_verify:attempts:a@b.com")).isEqualTo(600);
    }

    @Test
    void verifyWithoutStoredCodeIsExpired() {
        FakeRedis r = new FakeRedis(true);
        EmailVerificationService s = new EmailVerificationService(r.mock, turnstile, email);
        assertThatThrownBy(() -> s.verifyCode("a@b.com", "123456"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getMessage()).isEqualTo("인증코드가 만료되었습니다. 다시 요청해주세요.");
                });
    }

    @Test
    void inMemoryFallbackWhenRedisDisabled() {
        FakeRedis r = new FakeRedis(false);
        EmailVerificationService s = new EmailVerificationService(r.mock, turnstile, email);

        s.requestCode("a@b.com", "", null);
        String code = sentCode();
        assertThat(r.data).isEmpty();

        assertThatThrownBy(() -> s.requestCode("a@b.com", "", null))
                .hasMessageStartingWith("인증코드 재전송은 ").hasMessageEndingWith("초 후에 가능합니다.");

        String wrong = code.equals("111111") ? "222222" : "111111";
        assertThatThrownBy(() -> s.verifyCode("a@b.com", wrong)).hasMessage("인증코드가 올바르지 않습니다. (4회 남음)");
        s.verifyCode("a@b.com", code);
        s.assertVerified("a@b.com");
        assertThatThrownBy(() -> s.assertVerified("a@b.com")).hasMessage("이메일 인증이 필요합니다.");
    }

    @Test
    void assertVerifiedWithoutVerificationIs400() {
        EmailVerificationService s = new EmailVerificationService(new FakeRedis(true).mock, turnstile, email);
        assertThatThrownBy(() -> s.assertVerified("a@b.com"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
