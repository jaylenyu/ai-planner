package us.dateplanner.notification;

import java.util.List;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import us.dateplanner.security.AuthenticatedUser;

@RestController
@RequestMapping("/notification")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping("/unread")
    public List<NotificationResponse> listUnread(@AuthenticationPrincipal AuthenticatedUser user) {
        return notificationService.listUnread(user.userId());
    }

    @PatchMapping("/read-all")
    public Map<String, Object> markAllRead(@AuthenticationPrincipal AuthenticatedUser user) {
        return notificationService.markAllRead(user.userId());
    }

    @PatchMapping("/{id}/read")
    public Map<String, Object> markRead(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id) {
        return notificationService.markRead(user.userId(), id);
    }
}
