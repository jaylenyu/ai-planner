package us.dateplanner.repository;

import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import us.dateplanner.entity.PlanMemo;

public interface PlanMemoRepository extends JpaRepository<PlanMemo, String> {

    @EntityGraph(attributePaths = "author")
    List<PlanMemo> findByPlanIdOrderByCreatedAtAsc(String planId);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from PlanMemo m where m.id = :id and m.authorId = :authorId and m.planId = :planId")
    int deleteOwned(@Param("id") String id, @Param("authorId") String authorId, @Param("planId") String planId);
}
