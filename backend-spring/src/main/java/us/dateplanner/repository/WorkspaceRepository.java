package us.dateplanner.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import us.dateplanner.entity.Workspace;

public interface WorkspaceRepository extends JpaRepository<Workspace, String> {

    /** Members/invites are removed by the DB's ON DELETE CASCADE, plans are detached by SET NULL. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from Workspace w where w.id = :id")
    int deleteWorkspaceById(@Param("id") String id);
}
