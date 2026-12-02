package us.dateplanner.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.WorkspaceMember;

public interface WorkspaceMemberRepository extends JpaRepository<WorkspaceMember, String> {

    /** userId is unique in WorkspaceMember. */
    @EntityGraph(attributePaths = "workspace")
    Optional<WorkspaceMember> findByUserId(String userId);

    @EntityGraph(attributePaths = "workspace")
    Optional<WorkspaceMember> findByUserIdAndWorkspaceId(String userId, String workspaceId);

    @EntityGraph(attributePaths = "user")
    List<WorkspaceMember> findByWorkspaceIdOrderByJoinedAtAsc(String workspaceId);

    List<WorkspaceMember> findByWorkspaceIdAndUserIdNot(String workspaceId, String userId);
}
