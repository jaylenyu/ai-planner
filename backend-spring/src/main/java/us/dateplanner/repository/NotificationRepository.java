package us.dateplanner.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.Notification;

public interface NotificationRepository extends JpaRepository<Notification, String> {
}
