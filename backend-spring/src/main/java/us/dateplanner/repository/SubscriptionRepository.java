package us.dateplanner.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.Subscription;

public interface SubscriptionRepository extends JpaRepository<Subscription, String> {
}
