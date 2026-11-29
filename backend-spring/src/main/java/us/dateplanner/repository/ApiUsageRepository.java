package us.dateplanner.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.ApiUsage;

public interface ApiUsageRepository extends JpaRepository<ApiUsage, String> {
}
