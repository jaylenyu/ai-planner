package us.dateplanner.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import us.dateplanner.entity.OAuthLoginCode;

public interface OAuthLoginCodeRepository extends JpaRepository<OAuthLoginCode, String> {

    Optional<OAuthLoginCode> findByCode(String code);

    /** deleteMany({where:{id}}) equivalent: returns the number of deleted rows (1-use guarantee). */
    @Transactional
    @Modifying
    @Query("delete from OAuthLoginCode c where c.id = :id")
    int deleteByIdReturningCount(@Param("id") String id);
}
