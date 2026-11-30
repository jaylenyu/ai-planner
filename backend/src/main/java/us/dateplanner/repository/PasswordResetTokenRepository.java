package us.dateplanner.repository;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.PasswordResetToken;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, String> {

    Optional<PasswordResetToken> findFirstByTokenAndUsedFalseAndExpiresAtAfter(String token, Instant now);
}
