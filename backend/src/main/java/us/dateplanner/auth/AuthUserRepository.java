package us.dateplanner.auth;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.User;

/** Auth-specific User queries (kept apart from the shared UserRepository to avoid merge conflicts). */
public interface AuthUserRepository extends JpaRepository<User, String> {

    Optional<User> findByEmail(String email);

    Optional<User> findByGoogleId(String id);

    Optional<User> findByKakaoId(String id);

    Optional<User> findByNaverId(String id);

    Optional<User> findFirstByEmailAndIdNot(String email, String id);

    Optional<User> findFirstByGoogleIdAndIdNot(String providerId, String id);

    Optional<User> findFirstByKakaoIdAndIdNot(String providerId, String id);

    Optional<User> findFirstByNaverIdAndIdNot(String providerId, String id);
}
