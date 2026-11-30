package us.dateplanner.user;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import us.dateplanner.config.AppProperties;

/** Port of NestJS UserCleanupService: nightly token cleanup (03:30 KST) and expired-user hard delete (03:00 KST). */
@Service
public class UserCleanupService {

    private static final Logger log = LoggerFactory.getLogger(UserCleanupService.class);

    private final EntityManager em;
    private final TransactionTemplate tx;
    private final AppProperties props;
    private final Clock clock;

    @Autowired
    public UserCleanupService(EntityManager em, PlatformTransactionManager txManager, AppProperties props) {
        this(em, txManager, props, Clock.systemUTC());
    }

    UserCleanupService(EntityManager em, PlatformTransactionManager txManager, AppProperties props, Clock clock) {
        this.em = em;
        this.tx = new TransactionTemplate(txManager);
        this.props = props;
        this.clock = clock;
    }

    @Scheduled(cron = "0 30 18 * * *", zone = "UTC") // 03:30 KST = 18:30 UTC
    public void deleteExpiredTokens() {
        if (!props.schedulerEnabled()) {
            return;
        }

        Instant now = Instant.now(clock);
        int[] counts = tx.execute(status -> new int[] {
            em.createQuery("delete from RefreshToken r where r.expiresAt < :now")
                    .setParameter("now", now).executeUpdate(),
            em.createQuery("delete from PasswordResetToken t where t.expiresAt < :now or t.used = true")
                    .setParameter("now", now).executeUpdate(),
            em.createQuery("delete from OAuthLoginCode c where c.expiresAt < :now")
                    .setParameter("now", now).executeUpdate(),
        });
        log.info("Deleted expired tokens: refresh={}, reset={}, oauthCode={}", counts[0], counts[1], counts[2]);
    }

    @Scheduled(cron = "0 0 18 * * *", zone = "UTC") // 03:00 KST = 18:00 UTC
    public void hardDeleteExpiredUsers() {
        if (!props.schedulerEnabled()) {
            return;
        }

        Instant cutoff = Instant.now(clock).minus(Duration.ofDays(30));
        List<String> ids = em.createQuery("select u.id from User u where u.deletedAt < :cutoff", String.class)
                .setParameter("cutoff", cutoff)
                .setMaxResults(200)
                .getResultList();

        if (ids.isEmpty()) {
            return;
        }

        log.info("Hard-deleting {} expired user(s)", ids.size());

        for (String id : ids) {
            try {
                tx.executeWithoutResult(status -> {
                    em.createQuery("delete from PasswordResetToken t where t.userId = :id")
                            .setParameter("id", id).executeUpdate();
                    em.createQuery("delete from RefreshToken r where r.userId = :id")
                            .setParameter("id", id).executeUpdate();
                    em.createQuery("delete from Plan p where p.userId = :id")
                            .setParameter("id", id).executeUpdate();
                    // Prisma user.delete throws when no row matches; keep that so the transaction rolls back.
                    int deleted = em.createQuery("delete from User u where u.id = :id")
                            .setParameter("id", id).executeUpdate();
                    if (deleted != 1) {
                        throw new IllegalStateException("User " + id + " not found");
                    }
                });
                log.info("Hard-deleted user {}", id);
            } catch (Exception e) {
                log.error("Hard-delete failed for user {}:", id, e);
            }
        }
    }
}
