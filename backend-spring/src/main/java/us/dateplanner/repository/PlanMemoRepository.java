package us.dateplanner.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.PlanMemo;

public interface PlanMemoRepository extends JpaRepository<PlanMemo, String> {
}
