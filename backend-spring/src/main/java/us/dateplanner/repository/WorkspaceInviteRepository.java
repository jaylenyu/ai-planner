package us.dateplanner.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.WorkspaceInvite;

public interface WorkspaceInviteRepository extends JpaRepository<WorkspaceInvite, String> {
}
