package us.dateplanner.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.Payment;

public interface PaymentRepository extends JpaRepository<Payment, String> {
}
