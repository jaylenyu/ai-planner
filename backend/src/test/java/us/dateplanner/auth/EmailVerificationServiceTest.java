package us.dateplanner.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import us.dateplanner.common.ApiException;
import us.dateplanner.email.EmailService;
import us.dateplanner.shared.captcha.TurnstileService;

/** Runs against the real RedisService in its in-memory mode (the production setup without REDIS_HOST). */
class EmailVerificationServiceTest {

    TurnstileService turnstile = mock(TurnstileService.class);
    EmailService email = mock(EmailService.class);
    FakeRedis r = new FakeRedis(false);
    EmailVerificationService s = new EmailVerificationService(r.mock, turnstile, email);

    private String sentCode() {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(email).sendVerificationCode(anyString(), code.capture());
        return code.getValue();
    }

    private static String wrongOf(String code) {
        return code.equals("111111") ? "222222" : "111111";
    }

    @Test
    void storesCodeWithTtlsAndSendsMail() {
        s.requestCode("  User@Example.com ", "cap", "1.2.3.4");

        verify(turnstile).verify("cap", "1.2.3.4");
        String code = sentCode();
        assertThat(code).matches("\\d{6}");
        assertThat(r.value("email_verify:code:user@example.com")).isEqualTo(code);
        assertThat(r.ttl("email_verify:code:user@example.com")).isBetween(179L, 180L);
        assertThat(r.ttl("email_verify:resend:user@example.com")).isBetween(59L, 60L);
    }

    @Test
    void resendCooldownWorksWithoutRedis() {
        s.requestCode("a@b.com", "", null);

        assertThatThrownBy(() -> s.requestCode("a@b.com", "", null))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                    assertThat(e.getMessage()).matches("인증코드 재전송은 (59|60)초 후에 가능합니다\\.");
                    assertThat(e.isMessageOnly()).isTrue();
                });
        // other e-mails are not affected
        s.requestCode("c@d.com", "", null);
    }

    @Test
    void concurrentRequestsOnlySendOneMail() throws Exception {
        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger accepted = new AtomicInteger();
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            fs.add(pool.submit(() -> {
                go.await();
                try {
                    s.requestCode("race@b.com", "", null);
                    accepted.incrementAndGet();
                } catch (ApiException e) {
                    // cooldown
                }
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : fs) f.get();
        pool.shutdown();
        assertThat(accepted.get()).isEqualTo(1);
    }

    @Test
    void mailFailureRollsBackKeys() {
        doThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "x")).when(email).sendVerificationCode(anyString(), anyString());

        assertThatThrownBy(() -> s.requestCode("a@b.com", "", null)).isInstanceOf(ApiException.class);
        assertThat(r.has("email_verify:code:a@b.com")).isFalse();
        assertThat(r.has("email_verify:resend:a@b.com")).isFalse();
    }

    @Test
    void verifyCodeSuccessSetsPassedMarkerAndClearsCode() {
        s.requestCode("a@b.com", "", null);
        String code = sentCode();

        s.verifyCode("A@b.com", code);

        assertThat(r.has("email_verify:code:a@b.com")).isFalse();
        assertThat(r.value("email_verify:passed:a@b.com")).isEqualTo("1");
        assertThat(r.ttl("email_verify:passed:a@b.com")).isBetween(599L, 600L);

        s.assertVerified("a@b.com"); // consumes the marker
        assertThatThrownBy(() -> s.assertVerified("a@b.com")).hasMessage("이메일 인증이 필요합니다.");
    }

    @Test
    void wrongCodeCountsDownAndLocksAfterFiveAttempts() {
        s.requestCode("a@b.com", "", null);
        String right = sentCode();
        String wrong = wrongOf(right);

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
        assertThat(r.ttl("email_verify:attempts:a@b.com")).isBetween(599L, 600L);
    }

    @Test
    void concurrentGuessesNeverEvaluateMoreThanMaxAttempts() throws Exception {
        s.requestCode("a@b.com", "", null);
        String right = sentCode();
        String wrong = wrongOf(right);

        int threads = 40;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger wrongAnswers = new AtomicInteger();
        AtomicInteger exceeded = new AtomicInteger();
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            fs.add(pool.submit(() -> {
                go.await();
                try {
                    s.verifyCode("a@b.com", wrong);
                } catch (ApiException e) {
                    if (e.getMessage().startsWith("인증코드가 올바르지 않습니다")) wrongAnswers.incrementAndGet();
                    else if (e.getMessage().startsWith("인증 시도 횟수가 초과")) exceeded.incrementAndGet();
                }
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : fs) f.get();
        pool.shutdown();

        // exactly MAX_ATTEMPTS guesses reach the comparison (the last one already reports "exceeded"), rest refused
        assertThat(wrongAnswers.get()).isEqualTo(EmailVerificationService.MAX_ATTEMPTS - 1);
        assertThat(exceeded.get()).isEqualTo(threads - wrongAnswers.get());
        // and the correct code no longer works
        assertThatThrownBy(() -> s.verifyCode("a@b.com", right)).hasMessageStartingWith("인증 시도 횟수가 초과");
    }

    @Test
    void resendDoesNotResetTheAttemptCounter() {
        s.requestCode("a@b.com", "", null);
        String first = sentCode();
        String wrong = wrongOf(first);
        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> s.verifyCode("a@b.com", wrong)).isInstanceOf(ApiException.class);
        }
        // simulate the cooldown passing, then a resend
        r.mock.delete("email_verify:resend:a@b.com");
        s.requestCode("a@b.com", "", null);

        assertThat(r.value("email_verify:attempts:a@b.com")).isEqualTo("3");
    }

    @Test
    void dailyAttemptCapSurvivesResendsAndRejectsEvenTheRightCode() {
        String wrong = "000000";
        int total = 0;
        // keep requesting fresh codes and burning attempts: the daily total still caps at MAX_DAILY_ATTEMPTS
        while (total < EmailVerificationService.MAX_DAILY_ATTEMPTS) {
            r.mock.delete("email_verify:resend:a@b.com");
            r.mock.delete("email_verify:attempts:a@b.com"); // what an expiring window / old reset would have done
            s.requestCode("a@b.com", "", null);
            for (int i = 0; i < EmailVerificationService.MAX_ATTEMPTS && total < EmailVerificationService.MAX_DAILY_ATTEMPTS; i++) {
                total++;
                try {
                    s.verifyCode("a@b.com", wrong);
                } catch (ApiException ignored) {
                    // expected
                }
            }
        }
        r.mock.delete("email_verify:resend:a@b.com");
        r.mock.delete("email_verify:attempts:a@b.com");
        s.requestCode("a@b.com", "", null);
        String finalCode = r.value("email_verify:code:a@b.com");
        assertThat(finalCode).isNotNull();
        String code = finalCode;
        assertThatThrownBy(() -> s.verifyCode("a@b.com", code)).hasMessageStartingWith("인증 시도 횟수가 초과");
    }

    @Test
    void concurrentCorrectGuessesConsumeTheCodeOnce() throws Exception {
        s.requestCode("a@b.com", "", null);
        String right = sentCode();

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            fs.add(pool.submit(() -> {
                go.await();
                try {
                    s.verifyCode("a@b.com", right);
                    ok.incrementAndGet();
                } catch (ApiException ignored) {
                    // lost the race
                }
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : fs) f.get();
        pool.shutdown();
        assertThat(ok.get()).isEqualTo(1);
    }

    @Test
    void verifyWithoutStoredCodeIsExpired() {
        assertThatThrownBy(() -> s.verifyCode("a@b.com", "123456"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getMessage()).isEqualTo("인증코드가 만료되었습니다. 다시 요청해주세요.");
                });
    }

    @Test
    void assertVerifiedWithoutVerificationIs400() {
        assertThatThrownBy(() -> s.assertVerified("a@b.com"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void passedMarkerCanBeConsumedByOnlyOneConcurrentRegistration() throws Exception {
        s.requestCode("a@b.com", "", null);
        s.verifyCode("a@b.com", sentCode());

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            fs.add(pool.submit(() -> {
                go.await();
                try {
                    s.assertVerified("a@b.com");
                    ok.incrementAndGet();
                } catch (ApiException ignored) {
                    // marker already consumed
                }
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : fs) f.get();
        pool.shutdown();
        assertThat(ok.get()).isEqualTo(1);
    }
}
