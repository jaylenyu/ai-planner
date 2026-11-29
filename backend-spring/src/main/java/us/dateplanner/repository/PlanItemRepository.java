package us.dateplanner.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.PlanItem;

public interface PlanItemRepository extends JpaRepository<PlanItem, String> {
}
