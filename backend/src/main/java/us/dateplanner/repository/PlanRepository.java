package us.dateplanner.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import us.dateplanner.entity.Plan;

public interface PlanRepository extends JpaRepository<Plan, String> {

    String ACCESSIBLE = "((p.userId = :userId and p.workspaceId is null)"
            + " or p.workspaceId in (select m.workspaceId from WorkspaceMember m where m.userId = :userId))";

    @EntityGraph(attributePaths = {"category", "workspace", "user"})
    @Query("select p from Plan p where p.id = :id and " + ACCESSIBLE)
    Optional<Plan> findAccessibleById(@Param("id") String id, @Param("userId") String userId);

    @EntityGraph(attributePaths = {"category", "workspace", "user"})
    Optional<Plan> findByIdAndUserId(String id, String userId);

    @EntityGraph(attributePaths = {"category", "workspace", "user"})
    @Query("select p from Plan p where p.userId = :userId and p.workspaceId is null"
            + " and (:categoryId is null or p.categoryId = :categoryId) order by p.createdAt desc")
    List<Plan> listPersonal(@Param("userId") String userId, @Param("categoryId") String categoryId);

    @EntityGraph(attributePaths = {"category", "workspace", "user"})
    @Query("select p from Plan p where p.workspaceId in (select m.workspaceId from WorkspaceMember m where m.userId = :userId)"
            + " and (:categoryId is null or p.categoryId = :categoryId) order by p.createdAt desc")
    List<Plan> listShared(@Param("userId") String userId, @Param("categoryId") String categoryId);

    @EntityGraph(attributePaths = {"category", "workspace", "user"})
    @Query("select p from Plan p where " + ACCESSIBLE
            + " and (:categoryId is null or p.categoryId = :categoryId) order by p.createdAt desc")
    List<Plan> listAll(@Param("userId") String userId, @Param("categoryId") String categoryId);

    List<Plan> findTop50ByUserIdAndModeOrderByCreatedAtDesc(String userId, String mode);

    List<Plan> findByWorkspaceId(String workspaceId);

    /** Optimistic update (Prisma updateMany where id + updatedAt). Returns the affected row count. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Plan p set p.summary = :summary, p.categoryId = :categoryId, p.updatedAt = :now"
            + " where p.id = :id and p.updatedAt = :expected")
    int updateIfUnchanged(
            @Param("id") String id,
            @Param("expected") Instant expected,
            @Param("summary") String summary,
            @Param("categoryId") String categoryId,
            @Param("now") Instant now);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Plan p set p.updatedAt = :now where p.id = :id and p.updatedAt = :expected")
    int touchIfUnchanged(@Param("id") String id, @Param("expected") Instant expected, @Param("now") Instant now);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Plan p set p.workspaceId = :workspaceId, p.categoryId = null, p.updatedAt = :now"
            + " where p.id = :id and p.userId = :userId and p.workspaceId is null and p.updatedAt = :expected")
    int shareIfUnchanged(
            @Param("id") String id,
            @Param("userId") String userId,
            @Param("expected") Instant expected,
            @Param("workspaceId") String workspaceId,
            @Param("now") Instant now);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Plan p set p.workspaceId = null, p.updatedAt = :now where p.workspaceId = :workspaceId")
    int detachFromWorkspace(@Param("workspaceId") String workspaceId, @Param("now") Instant now);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from Plan p where p.id = :id")
    int deletePlanById(@Param("id") String id);
}
