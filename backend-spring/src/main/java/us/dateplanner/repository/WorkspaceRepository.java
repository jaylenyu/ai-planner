package us.dateplanner.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.Workspace;

public interface WorkspaceRepository extends JpaRepository<Workspace, String> {
}
