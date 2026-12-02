package us.dateplanner.repository;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import us.dateplanner.entity.ApiUsage;

public interface ApiUsageRepository extends JpaRepository<ApiUsage, String> {

    long countByEndpointAndTimestampGreaterThanEqual(String endpoint, Instant since);

    long countByUserIdAndEndpointAndTimestampGreaterThanEqual(String userId, String endpoint, Instant since);

    long countByIpAddressAndEndpointAndTimestampGreaterThanEqual(String ipAddress, String endpoint, Instant since);

    long countByEndpoint(String endpoint);

    long countByUserIdAndEndpoint(String userId, String endpoint);

    @Query("select coalesce(sum(a.cost), 0.0) from ApiUsage a where a.timestamp >= :since")
    double sumCostSince(@Param("since") Instant since);

    @Transactional
    @Modifying
    @Query("delete from ApiUsage a where a.timestamp < :before")
    int deleteOlderThan(@Param("before") Instant before);
}
