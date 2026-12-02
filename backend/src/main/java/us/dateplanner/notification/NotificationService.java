package us.dateplanner.notification;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import us.dateplanner.common.ApiException;
import us.dateplanner.entity.Notification;
import us.dateplanner.entity.User;
import us.dateplanner.repository.NotificationRepository;
import us.dateplanner.repository.UserRepository;

@Service
public class NotificationService {

    private final NotificationRepository notifications;
    private final UserRepository users;

    public NotificationService(NotificationRepository notifications, UserRepository users) {
        this.notifications = notifications;
        this.users = users;
    }

    public List<NotificationResponse> listUnread(String userId) {
        return notifications.findTop50ByUserIdAndReadFalseOrderByCreatedAtDesc(userId).stream()
                .map(NotificationResponse::of)
                .toList();
    }

    /** Respects the user's inAppNotificationsEnabled preference; returns null when skipped. */
    public Notification create(String userId, String type, Map<String, Object> payload) {
        boolean enabled = users.findById(userId).map(u -> Boolean.TRUE.equals(u.getInAppNotificationsEnabled())).orElse(false);
        if (!enabled) return null;
        return notifications.save(build(userId, type, payload));
    }

    /** @return number of notifications created */
    public int createMany(List<String> userIds, String type, Map<String, Object> payload) {
        if (userIds.isEmpty()) return 0;
        List<String> enabledIds = users.findAllById(userIds).stream()
                .filter(u -> Boolean.TRUE.equals(u.getInAppNotificationsEnabled()))
                .map(User::getId)
                .toList();
        if (enabledIds.isEmpty()) return 0;
        notifications.saveAll(enabledIds.stream().map(id -> build(id, type, payload)).toList());
        return enabledIds.size();
    }

    public Map<String, Object> markRead(String userId, String id) {
        if (notifications.markRead(id, userId) == 0) {
            throw ApiException.notFound("알림을 찾을 수 없습니다.");
        }
        return Map.of("updated", true);
    }

    public Map<String, Object> markAllRead(String userId) {
        notifications.markAllRead(userId);
        return Map.of("updated", true);
    }

    private static Notification build(String userId, String type, Map<String, Object> payload) {
        Notification n = new Notification();
        n.setUserId(userId);
        n.setType(type);
        n.setPayload(payload);
        return n;
    }
}
