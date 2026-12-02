package us.dateplanner.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.WorkspaceInvite;

public interface WorkspaceInviteRepository extends JpaRepository<WorkspaceInvite, String> {

    @EntityGraph(attributePaths = "workspace")
    Optional<WorkspaceInvite> findByToken(String token);

    List<WorkspaceInvite> findByWorkspaceIdAndStatusAndExpiresAtAfterOrderByCreatedAtDesc(
            String workspaceId, String status, Instant now);

    List<WorkspaceInvite> findByWorkspaceIdOrderByCreatedAtDesc(String workspaceId);

    long countByInviterIdAndCreatedAtAfter(String inviterId, Instant after);

    long countByWorkspaceIdAndCreatedAtAfter(String workspaceId, Instant after);
}
