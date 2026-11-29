package us.dateplanner.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.Plan;

public interface PlanRepository extends JpaRepository<Plan, String> {
}
