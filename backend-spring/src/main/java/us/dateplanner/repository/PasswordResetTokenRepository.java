package us.dateplanner.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.PasswordResetToken;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, String> {
}
