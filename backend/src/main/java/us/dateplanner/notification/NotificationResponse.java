package us.dateplanner.notification;

import java.time.Instant;
import java.util.Map;
import us.dateplanner.entity.Notification;

/** Prisma Notification row. */
public record NotificationResponse(
        String id, String userId, String type, Map<String, Object> payload, Boolean read, Instant createdAt) {

    public static NotificationResponse of(Notification n) {
        return new NotificationResponse(n.getId(), n.getUserId(), n.getType(), n.getPayload(), n.getRead(), n.getCreatedAt());
    }
}
