package us.dateplanner.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.Subscription;

public interface SubscriptionRepository extends JpaRepository<Subscription, String> {

    Optional<Subscription> findByUserId(String userId);
}
