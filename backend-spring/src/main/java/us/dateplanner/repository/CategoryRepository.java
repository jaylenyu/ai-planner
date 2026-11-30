package us.dateplanner.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.Category;

public interface CategoryRepository extends JpaRepository<Category, String> {

    List<Category> findByUserIdOrderByCreatedAtAsc(String userId);

    Optional<Category> findByIdAndUserId(String id, String userId);
}
