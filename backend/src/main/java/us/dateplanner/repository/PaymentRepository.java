package us.dateplanner.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import us.dateplanner.entity.Payment;

public interface PaymentRepository extends JpaRepository<Payment, String> {

    Optional<Payment> findByOrderId(String orderId);

    /** A still-open (READY) payment of the user with this amount created after the given instant, newest first. */
    Optional<Payment> findFirstByUserIdAndStatusAndAmountAndCreatedAtAfterOrderByCreatedAtDesc(
            String userId, String status, Integer amount, java.time.Instant createdAfter);

    long countByUserIdAndStatusAndCreatedAtAfter(String userId, String status, java.time.Instant createdAfter);

    /** Payment with its subscription and the payer (Prisma: include subscription + user.email). */
    @Query("select p from Payment p join fetch p.subscription left join fetch p.user where p.orderId = :orderId")
    Optional<Payment> findDetailedByOrderId(@Param("orderId") String orderId);
}
