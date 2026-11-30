package us.dateplanner.payment;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import us.dateplanner.payment.PaymentDtos.SubscriptionStatusResponse;
import us.dateplanner.security.AuthenticatedUser;

@RestController
@RequestMapping("/subscription")
public class SubscriptionController {

    private final PaymentService paymentService;

    public SubscriptionController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @GetMapping("/status")
    public SubscriptionStatusResponse status(@AuthenticationPrincipal AuthenticatedUser user) {
        return paymentService.getStatus(user.userId());
    }

    @DeleteMapping("/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@AuthenticationPrincipal AuthenticatedUser user) {
        paymentService.cancelByUser(user.userId());
    }

    @PostMapping("/resubscribe")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resubscribe(@AuthenticationPrincipal AuthenticatedUser user) {
        paymentService.resubscribeByUser(user.userId());
    }
}
