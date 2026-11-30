package us.dateplanner.repository;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import us.dateplanner.entity.PlanItem;

public interface PlanItemRepository extends JpaRepository<PlanItem, String> {

    List<PlanItem> findByPlanIdOrderByOrderAsc(String planId);

    /** One query for many plans (avoids N+1 on list). */
    List<PlanItem> findByPlanIdInOrderByOrderAsc(Collection<String> planIds);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from PlanItem i where i.id = :id")
    int deleteItemById(@Param("id") String id);

    /** Re-numbers "order" to 1..n for the remaining items of a plan (original used raw ROW_NUMBER() SQL). */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            value = """
                    UPDATE "PlanItem" AS pi
                    SET "order" = sub.rn
                    FROM (
                      SELECT id, ROW_NUMBER() OVER (ORDER BY "order" ASC) AS rn
                      FROM "PlanItem"
                      WHERE "planId" = :planId AND id != :itemId
                    ) AS sub
                    WHERE pi.id = sub.id AND pi."order" != sub.rn
                    """,
            nativeQuery = true)
    int renumberExcluding(@Param("planId") String planId, @Param("itemId") String itemId);
}
