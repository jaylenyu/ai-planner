package us.dateplanner.repository;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import us.dateplanner.entity.PasswordResetToken;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, String> {

    /** UPDATE ... WHERE used = false: 1 only for the single caller that consumed the token. */
    @Transactional
    @Modifying
    @Query("update PasswordResetToken t set t.used = true where t.id = :id and t.used = false")
    int markUsed(@Param("id") String id);

    Optional<PasswordResetToken> findFirstByTokenAndUsedFalseAndExpiresAtAfter(String token, Instant now);
}
