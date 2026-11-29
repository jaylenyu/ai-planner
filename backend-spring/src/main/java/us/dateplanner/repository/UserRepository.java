package us.dateplanner.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import us.dateplanner.entity.User;

public interface UserRepository extends JpaRepository<User, String> {
}
