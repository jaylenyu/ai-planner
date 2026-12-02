package us.dateplanner.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import us.dateplanner.entity.RefreshToken;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, String> {

    Optional<RefreshToken> findByToken(String token);

    /** deleteMany({where:{id}}) equivalent: returns the number of deleted rows (1-use guarantee). */
    @Transactional
    @Modifying
    @Query("delete from RefreshToken r where r.id = :id")
    int deleteByIdReturningCount(@Param("id") String id);

    @Transactional
    @Modifying
    @Query("delete from RefreshToken r where r.token = :token")
    int deleteByTokenValue(@Param("token") String token);

    @Transactional
    @Modifying
    @Query("delete from RefreshToken r where r.userId = :userId")
    int deleteAllByUserId(@Param("userId") String userId);
}
