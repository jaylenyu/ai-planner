package us.dateplanner.email;

import jakarta.mail.internet.MimeMessage;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import us.dateplanner.common.ApiException;
import us.dateplanner.config.AppProperties;

/** Port of modules/email/email.service.ts (nodemailer -> JavaMailSender). */
@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);
    private static final String DEFAULT_FROM = "DatePlanner <no-reply@date-planner.us>";
    private static final String DEFAULT_SUPPORT = "jaylenyu96@gmail.com";

    /** Input of the payment receipt mail (NestJS PaymentReceiptInput). */
    public record PaymentReceipt(
            String to, String orderId, String paymentKey, long amount, String method,
            Instant paidAt, Instant currentPeriodEnd) {}

    private final AppProperties props;
    /** null when EMAIL_HOST/EMAIL_USER/EMAIL_PASS are not all set (mail is then refused with 503). */
    private final JavaMailSender sender;

    @Autowired
    public EmailService(AppProperties props, Environment env) {
        this(props, buildSender(props, env));
    }

    EmailService(AppProperties props, JavaMailSender sender) {
        this.props = props;
        this.sender = sender;
    }

    private static JavaMailSender buildSender(AppProperties props, Environment env) {
        String host = trim(env.getProperty("spring.mail.host"));
        String user = trim(env.getProperty("spring.mail.username"));
        String pass = trim(env.getProperty("spring.mail.password"));
        if (host.isEmpty() || user.isEmpty() || pass.isEmpty()) {
            return null;
        }
        boolean secure = props.email() != null && props.email().secure();
        JavaMailSenderImpl impl = new JavaMailSenderImpl();
        impl.setHost(host);
        impl.setPort(env.getProperty("spring.mail.port", Integer.class, 587));
        impl.setUsername(user);
        impl.setPassword(pass);
        impl.setDefaultEncoding("UTF-8");
        String proto = secure ? "smtps" : "smtp";
        impl.setProtocol(proto);
        Properties p = impl.getJavaMailProperties();
        p.put("mail." + proto + ".auth", "true");
        if (!secure) p.put("mail.smtp.starttls.enable", "true");
        // explicit timeouts so a stalled SMTP server cannot hang the request thread
        p.put("mail." + proto + ".connectiontimeout", "10000");
        p.put("mail." + proto + ".timeout", "10000");
        p.put("mail." + proto + ".writetimeout", "10000");
        return impl;
    }

    private static String trim(String s) {
        return s == null ? "" : s.strip();
    }

    private String from() {
        String f = props.email() == null ? null : props.email().from();
        return f == null || f.isEmpty() ? DEFAULT_FROM : f;
    }

    private String frontendUrl() {
        String u = props.frontendUrl();
        return u == null ? "http://localhost:3000" : u;
    }

    private void sendMail(String to, String subject, String html) {
        if (sender == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "이메일 전송 설정이 완료되지 않았습니다.");
        }
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
            helper.setFrom(from());
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(html, true);
            sender.send(message);
        } catch (Exception e) {
            log.error("이메일 전송 실패: {}", e.getMessage());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "이메일 전송에 실패했습니다. 잠시 후 다시 시도해주세요.");
        }
    }

    private static final String LAYOUT = """
            <!DOCTYPE html>
            <html lang="ko">
            <head><meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1.0"></head>
            <body style="margin:0;padding:0;background:#ffffff;">
            <table width="100%" cellpadding="0" cellspacing="0" style="background:#ffffff;padding:32px 0;">
              <tr><td align="center">
                <table width="480" cellpadding="0" cellspacing="0" style="background:#ffffff;border-radius:12px;overflow:hidden;font-family:-apple-system,BlinkMacSystemFont,'Helvetica Neue',Arial,sans-serif;">

                  <!-- 본문 -->
                  <tr>
                    <td style="padding:32px 32px 28px;">
                      {{BODY}}
                      <p style="margin:28px 0 0;font-size:13px;color:#999;line-height:1.6;">
                        이 메일을 중요 메일로 설정해주세요.<br>
                        그래야 DatePlanner가 보내는 이메일이 스팸으로 처리되지 않아요.<br>
                        요청하지 않은 경우 이 메일을 무시하셔도 됩니다.
                      </p>
                    </td>
                  </tr>

                  <!-- 푸터 -->
                  <tr>
                    <td style="border-top:1px solid #e8ecef;padding:24px 32px;">
                      <p style="margin:0 0 4px;font-size:13px;font-weight:700;color:#1a1a1a;">(주)데이트플래너</p>
                      <p style="margin:0;font-size:12px;color:#888;line-height:1.8;">
                        서비스 문의: <a href="mailto:jaylenyu96@gmail.com" style="color:#888;">jaylenyu96@gmail.com</a>
                      </p>
                      <p style="margin:12px 0 0;font-size:11px;color:#aaa;">
                        ※ 본 이메일은 발신 전용입니다. 이 메일에 회신하실 수 없습니다.
                      </p>
                    </td>
                  </tr>

                </table>
              </td></tr>
            </table>
            </body>
            </html>""";

    /** Escapes text that ends up inside HTML (element content or a double-quoted attribute). */
    static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    private static String buildHtml(String body) {
        return LAYOUT.replace("{{BODY}}", body);
    }

    private static String button(String hint, String url, String label) {
        return """
                <table width="100%" cellpadding="0" cellspacing="0">
                  <tr>
                    <td style="background:#ffffff;border:1px solid #e8ecef;border-radius:10px;padding:24px;text-align:center;">
                      <span style="display:block;font-size:13px;color:#888;margin-bottom:16px;">{{HINT}}</span>
                      <a href="{{URL}}" style="display:inline-block;padding:12px 32px;background:#5c67f2;color:#fff;text-decoration:none;border-radius:8px;font-size:15px;font-weight:600;">
                        {{LABEL}}
                      </a>
                    </td>
                  </tr>
                </table>"""
                .replace("{{HINT}}", hint).replace("{{URL}}", esc(url)).replace("{{LABEL}}", label);
    }

    private static String heading(String title) {
        return "<h1 style=\"margin:0 0 16px;font-size:18px;font-weight:700;color:#1a1a1a;\">" + title + "</h1>";
    }

    private static String intro(String html) {
        return "<p style=\"margin:0 0 24px;font-size:15px;color:#3d3d3d;line-height:1.6;\">" + html + "</p>";
    }

    public void sendVerificationCode(String to, String code) {
        String body = heading("[DatePlanner] 이메일 인증 안내")
                + intro("DatePlanner 회원 가입을 위한 인증번호는 <strong>" + code + "</strong> 에요.")
                + """
                <table width="100%" cellpadding="0" cellspacing="0">
                  <tr>
                    <td style="background:#ffffff;border:1px solid #e8ecef;border-radius:10px;padding:24px;text-align:center;">
                      <span style="display:block;font-size:13px;color:#888;margin-bottom:10px;">인증번호</span>
                      <span style="display:block;font-size:30px;font-weight:700;color:#1a1a1a;letter-spacing:6px;">{{CODE}}</span>
                    </td>
                  </tr>
                </table>
                <p style="margin:20px 0 0;font-size:13px;color:#888;">인증번호는 <strong>3분</strong> 동안 유효합니다.</p>"""
                        .replace("{{CODE}}", code);
        sendMail(to, "[DatePlanner] 이메일 인증 안내", buildHtml(body));
    }

    public void sendOauthAccountReminder(String to, List<String> providers) {
        String providerList = esc(String.join(", ", providers));
        String loginUrl = frontendUrl() + "/login";
        String body = heading("[DatePlanner] 로그인 방법 안내")
                + intro("이 이메일 주소는 <strong>" + providerList + "</strong> 소셜 계정으로 가입되어 있어요.<br>\n"
                        + "비밀번호 없이 소셜 로그인 버튼으로 바로 로그인할 수 있어요.")
                + button("아래 버튼으로 로그인하세요", loginUrl, "로그인 페이지로 이동");
        sendMail(to, "[DatePlanner] 로그인 방법 안내", buildHtml(body));
    }

    public void sendPasswordReset(String to, String token) {
        String resetUrl = frontendUrl() + "/reset-password?token=" + token;
        String body = heading("[DatePlanner] 비밀번호 재설정 안내")
                + intro("비밀번호 재설정을 요청하셨어요.<br>\n아래 버튼을 눌러 새 비밀번호를 설정해주세요.")
                + button("링크는 <strong>1시간</strong> 동안 유효합니다", resetUrl, "비밀번호 재설정");
        sendMail(to, "[DatePlanner] 비밀번호 재설정 안내", buildHtml(body));
    }

    public void sendWorkspaceInvite(String to, String workspaceName, String inviteUrl) {
        String body = heading("[DatePlanner] 커플 플랜 초대")
                + intro("<strong>" + esc(workspaceName) + "</strong> 커플 플랜에 초대되었어요.<br>\n"
                        + "수락하면 공유 일정과 메모 기능을 함께 사용할 수 있어요.")
                + button("초대 링크는 <strong>7일</strong> 동안 유효합니다", inviteUrl, "초대 수락하기");
        sendMail(to, "[DatePlanner] 커플 플랜 초대", buildHtml(body));
    }

    private static final Map<String, String> METHOD_LABELS = Map.of(
            "CARD", "Card",
            "TRANSFER", "Toss Bank Transfer",
            "MOBILE_PHONE", "Mobile Phone",
            "TOSSPAY", "Toss Pay",
            "KAKAOPAY", "KakaoPay",
            "NAVERPAY", "NaverPay");

    private static final DateTimeFormatter DATE_EN =
            DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US).withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DATE_TIME_KO =
            DateTimeFormatter.ofPattern("yyyy. MM. dd. HH:mm:ss", Locale.KOREA).withZone(ZoneOffset.UTC);

    public void sendPaymentReceipt(PaymentReceipt in) {
        String supportEmail = props.email() == null || props.email().supportEmail() == null
                || props.email().supportEmail().isEmpty() ? DEFAULT_SUPPORT : props.email().supportEmail();
        String methodLabel = METHOD_LABELS.getOrDefault(in.method(), in.method());
        String paidDate = DATE_EN.format(in.paidAt());
        String paidAtText = DATE_TIME_KO.format(in.paidAt());
        String renewalText = in.currentPeriodEnd() == null ? null : DATE_EN.format(in.currentPeriodEnd());
        String amount = NumberFormat.getIntegerInstance(Locale.KOREA).format(in.amount());

        String html = """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="UTF-8" />
                  <meta name="viewport" content="width=device-width,initial-scale=1.0" />
                </head>
                <body style="margin:0;padding:0;background:#ffffff;color:#1d1d1f;font-family:-apple-system,BlinkMacSystemFont,'Helvetica Neue',Arial,sans-serif;">
                  <table width="100%" cellpadding="0" cellspacing="0" style="background:#ffffff;padding:32px 16px;">
                    <tr>
                      <td align="center">
                        <table width="100%" cellpadding="0" cellspacing="0" style="max-width:560px;background:#ffffff;">
                          <tr>
                            <td style="padding:0 0 24px;">
                              <div style="font-size:28px;font-weight:700;letter-spacing:-0.02em;">DatePlanner</div>
                              <div style="font-size:24px;font-weight:600;letter-spacing:-0.02em;margin-top:4px;">Receipt</div>
                            </td>
                          </tr>
                          <tr>
                            <td style="padding:0 0 24px;font-size:16px;line-height:1.7;">
                              <div>{{PAID_DATE}}</div>
                              <div>Order ID: {{ORDER_ID}}</div>
                              {{PAYMENT_KEY}}
                              <div>DatePlanner Account: {{TO}}</div>
                            </td>
                          </tr>
                          <tr>
                            <td style="padding:24px 0;border-top:1px solid #e5e5e7;border-bottom:1px solid #e5e5e7;">
                              <div style="font-size:18px;font-weight:600;">DatePlanner</div>
                              <div style="font-size:16px;line-height:1.7;margin-top:8px;">
                                Couple Plan (Monthly)<br />
                                {{RENEWAL}}
                                Paid at {{PAID_AT}}
                              </div>
                              <div style="font-size:20px;font-weight:600;margin-top:12px;">₩{{AMOUNT}}</div>
                              <div style="font-size:14px;color:#6e6e73;margin-top:4px;">VAT included</div>
                            </td>
                          </tr>
                          <tr>
                            <td style="padding:24px 0;">
                              <div style="font-size:18px;font-weight:600;margin-bottom:12px;">Billing and Payment</div>
                              <div style="font-size:16px;line-height:1.8;">
                                {{TO}}<br />
                                {{METHOD}}<br />
                                ₩{{AMOUNT}}
                              </div>
                            </td>
                          </tr>
                          <tr>
                            <td style="padding:0 0 24px;font-size:14px;color:#6e6e73;line-height:1.8;">
                              If you have any questions about your bill, contact
                              <a href="mailto:{{SUPPORT}}" style="color:#06c;text-decoration:none;">{{SUPPORT}}</a>.<br />
                              This email confirms payment for your DatePlanner subscription. Your subscription renews automatically until you cancel.
                            </td>
                          </tr>
                          <tr>
                            <td style="padding:16px 0 0;border-top:1px solid #e5e5e7;font-size:13px;color:#6e6e73;line-height:1.8;">
                              <a href="{{FRONTEND}}/subscribe" style="color:#06c;text-decoration:none;">Manage Subscription</a><br />
                              <a href="mailto:{{SUPPORT}}" style="color:#06c;text-decoration:none;">Visit Support</a><br />
                              DatePlanner
                            </td>
                          </tr>
                        </table>
                      </td>
                    </tr>
                  </table>
                </body>
                </html>"""
                .replace("{{PAID_DATE}}", paidDate)
                .replace("{{ORDER_ID}}", esc(in.orderId()))
                .replace("{{PAYMENT_KEY}}", in.paymentKey() == null || in.paymentKey().isEmpty()
                        ? "" : "<div>Document: " + esc(in.paymentKey()) + "</div>")
                .replace("{{RENEWAL}}", renewalText == null ? "" : "Renews " + renewalText + "<br />\n")
                .replace("{{PAID_AT}}", paidAtText)
                .replace("{{AMOUNT}}", amount)
                .replace("{{METHOD}}", esc(methodLabel))
                .replace("{{SUPPORT}}", esc(supportEmail))
                .replace("{{FRONTEND}}", esc(frontendUrl()))
                .replace("{{TO}}", esc(in.to()));
        sendMail(in.to(), "[DatePlanner] Receipt", html);
    }
}
