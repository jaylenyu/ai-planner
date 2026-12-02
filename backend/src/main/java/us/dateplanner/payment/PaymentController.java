package us.dateplanner.payment;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import us.dateplanner.payment.PaymentDtos.ConfirmPaymentRequest;
import us.dateplanner.payment.PaymentDtos.PreparePaymentResponse;
import us.dateplanner.payment.PaymentDtos.SubscriptionStatusResponse;
import us.dateplanner.payment.PaymentDtos.WebhookAck;
import us.dateplanner.security.AuthenticatedUser;

@RestController
@RequestMapping("/payment")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @ResponseStatus(HttpStatus.CREATED) // Nest @Post defaults to 201
    @PostMapping("/prepare")
    public PreparePaymentResponse prepare(@AuthenticationPrincipal AuthenticatedUser user) {
        return paymentService.prepare(user.userId());
    }

    @ResponseStatus(HttpStatus.CREATED) // Nest @Post defaults to 201
    @PostMapping("/confirm")
    public SubscriptionStatusResponse confirm(
            @AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody ConfirmPaymentRequest request) {
        return paymentService.confirm(user.userId(), request);
    }

    /**
     * Public (see SecurityConfig.PUBLIC_PATHS) because Toss calls it. Authenticity comes from the signature headers
     * (when TOSS_WEBHOOK_SECRET is set) and from re-reading the payment from Toss, see PaymentService.
     */
    @ResponseStatus(HttpStatus.CREATED) // Nest @Post defaults to 201
    @PostMapping("/webhook")
    public WebhookAck webhook(
            @RequestBody(required = false) String rawBody,
            @RequestHeader(value = PaymentService.SIGNATURE_HEADER, required = false) String signature,
            @RequestHeader(value = PaymentService.TRANSMISSION_TIME_HEADER, required = false) String transmissionTime) {
        return paymentService.handleWebhook(rawBody, signature, transmissionTime);
    }
}
