package us.dateplanner.auth;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request/response bodies of the auth module (class-validator DTOs in NestJS). Validation messages follow
 * class-validator's English defaults, custom messages are kept verbatim.
 */
public final class AuthDtos {

    private AuthDtos() {}

    private static final String EMAIL_MSG = "email must be an email";

    public record RegisterRequest(
            @NotNull(message = EMAIL_MSG) @Email(message = EMAIL_MSG) String email,
            @NotNull(message = "nickname must be a string")
            @Size(min = 2, message = "nickname must be longer than or equal to 2 characters")
            @Size(max = 20, message = "nickname must be shorter than or equal to 20 characters") String nickname,
            @NotNull(message = "password must be a string")
            @Size(min = 8, message = "password must be longer than or equal to 8 characters")
            @Size(max = 32, message = "password must be shorter than or equal to 32 characters") String password,
            @NotNull(message = "이용약관에 동의해주세요.") @AssertTrue(message = "이용약관에 동의해주세요.") Boolean agreedTerms,
            @NotNull(message = "개인정보 처리방침에 동의해주세요.")
            @AssertTrue(message = "개인정보 처리방침에 동의해주세요.") Boolean agreedPrivacy) {}

    /** captchaToken: only read once failures piled up and app.security.login-lock.captcha-after-fails is set. */
    public record LoginRequest(
            @NotNull(message = EMAIL_MSG) @Email(message = EMAIL_MSG) String email,
            @NotNull(message = "password must be a string") String password,
            String captchaToken) {
        public LoginRequest(String email, String password) {
            this(email, password, null);
        }
    }

    public record RefreshRequest(
            @NotNull(message = "refresh_token must be a string") @JsonProperty("refresh_token") String refreshToken) {}

    public record OAuthExchangeRequest(@NotNull(message = "code must be a string") String code) {}

    /** captchaToken: required only when app.security.turnstile.required=true. */
    public record ForgotPasswordRequest(
            @NotNull(message = EMAIL_MSG) @Email(message = EMAIL_MSG) String email, String captchaToken) {
        public ForgotPasswordRequest(String email) {
            this(email, null);
        }
    }

    public record ResetPasswordRequest(
            @NotNull(message = "token must be a string") String token,
            @NotNull(message = "password must be a string")
            @Size(min = 8, message = "password must be longer than or equal to 8 characters")
            @Size(max = 32, message = "password must be shorter than or equal to 32 characters") String password) {}

    public record RequestEmailCodeRequest(
            @NotNull(message = EMAIL_MSG) @Email(message = EMAIL_MSG) String email,
            String captchaToken) {}

    public record VerifyEmailCodeRequest(
            @NotNull(message = EMAIL_MSG) @Email(message = EMAIL_MSG) String email,
            @NotNull(message = "인증코드는 6자리입니다.") @Size(min = 6, max = 6, message = "인증코드는 6자리입니다.") String code) {}

    public record CheckEmailRequest(@NotNull(message = EMAIL_MSG) @Email(message = EMAIL_MSG) String email) {}

    public record ChangePasswordRequest(
            String currentPassword,
            @NotNull(message = "newPassword must be a string")
            @Size(min = 8, message = "newPassword must be longer than or equal to 8 characters")
            @Size(max = 32, message = "newPassword must be shorter than or equal to 32 characters") String newPassword,
            String verifyToken) {}

    public record UpdateSettingsRequest(Boolean inAppNotificationsEnabled, Boolean emailNotificationsEnabled) {}

    public record DeleteMeRequest(String password, String verifyToken) {}

    public record VerifyPasswordSetupRequest(
            @NotNull(message = "6자리 인증코드를 입력해주세요.")
            @Size(min = 6, max = 6, message = "6자리 인증코드를 입력해주세요.") String code) {}

    public record CompleteOAuthSignupRequest(
            @NotNull(message = "token must be a string") String token,
            @NotNull(message = "nickname must be a string")
            @Size(min = 2, message = "nickname must be longer than or equal to 2 characters")
            @Size(max = 20, message = "nickname must be shorter than or equal to 20 characters") String nickname) {}

    /** currentPassword for password accounts, verifyToken (password-setup flow) for social-only accounts. */
    public record UpdateEmailRequest(
            @NotNull(message = EMAIL_MSG) @Email(message = EMAIL_MSG) String email,
            String currentPassword,
            String verifyToken) {
        public UpdateEmailRequest(String email) {
            this(email, null, null);
        }
    }

    public record UpdateNicknameRequest(
            @NotNull(message = "nickname must be a string")
            @Size(min = 2, message = "nickname must be longer than or equal to 2 characters")
            @Size(max = 20, message = "nickname must be shorter than or equal to 20 characters") String nickname) {}

    /** {access_token, refresh_token} */
    public record TokenPair(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("refresh_token") String refreshToken) {}
}
