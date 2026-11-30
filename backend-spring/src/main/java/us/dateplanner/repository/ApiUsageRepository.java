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

    /** Prisma: OR [{userId}, {ipAddress}] + endpoint + timestamp >= since. */
    @Query("select count(a) from ApiUsage a where (a.userId = :userId or a.ipAddress = :ip)"
            + " and a.endpoint = :endpoint and a.timestamp >= :since")
    long countByUserOrIp(@Param("userId") String userId, @Param("ip") String ip,
                         @Param("endpoint") String endpoint, @Param("since") Instant since);

    @Query("select coalesce(sum(a.cost), 0.0) from ApiUsage a where a.timestamp >= :since")
    double sumCostSince(@Param("since") Instant since);

    @Transactional
    @Modifying
    @Query("delete from ApiUsage a where a.timestamp < :before")
    int deleteOlderThan(@Param("before") Instant before);
}
