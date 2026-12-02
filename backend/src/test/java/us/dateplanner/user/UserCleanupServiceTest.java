package us.dateplanner.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;
import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import us.dateplanner.config.AppProperties;

class UserCleanupServiceTest {

    private static final Instant NOW = Instant.parse("2026-06-30T18:00:00Z");

    private final EntityManager em = mock(EntityManager.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    private final AppProperties props = mock(AppProperties.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private UserCleanupService service(boolean schedulerEnabled) {
        when(props.schedulerEnabled()).thenReturn(schedulerEnabled);
        when(txManager.getTransaction(any(TransactionDefinition.class))).thenAnswer(i -> new SimpleTransactionStatus());
        return new UserCleanupService(em, txManager, props, clock);
    }

    @Test
    void 스케줄은_원본과_같은_UTC_시각이다() throws Exception {
        Method tokens = UserCleanupService.class.getMethod("deleteExpiredTokens");
        Method users = UserCleanupService.class.getMethod("hardDeleteExpiredUsers");

        assertThat(tokens.getAnnotation(Scheduled.class).cron()).isEqualTo("0 30 18 * * *"); // 03:30 KST
        assertThat(tokens.getAnnotation(Scheduled.class).zone()).isEqualTo("UTC");
        assertThat(users.getAnnotation(Scheduled.class).cron()).isEqualTo("0 0 18 * * *"); // 03:00 KST
        assertThat(users.getAnnotation(Scheduled.class).zone()).isEqualTo("UTC");
    }

    @Test
    void SCHEDULER_ENABLED_false_이면_아무것도_하지_않는다() {
        UserCleanupService service = service(false);

        service.deleteExpiredTokens();
        service.hardDeleteExpiredUsers();

        verifyNoInteractions(em);
        verify(txManager, never()).getTransaction(any());
    }

    @Test
    void 만료_토큰_삭제는_한_트랜잭션에서_주입된_시계_기준으로_실행된다() {
        UserCleanupService service = service(true);
        Query q = mock(Query.class, RETURNS_SELF);
        when(q.executeUpdate()).thenReturn(1, 2, 3);
        when(em.createQuery(anyString())).thenReturn(q);

        service.deleteExpiredTokens();

        ArgumentCaptor<String> jpql = ArgumentCaptor.forClass(String.class);
        verify(em, times(3)).createQuery(jpql.capture());
        assertThat(jpql.getAllValues()).containsExactly(
                "delete from RefreshToken r where r.expiresAt < :now",
                "delete from PasswordResetToken t where t.expiresAt < :now or t.used = true",
                "delete from OAuthLoginCode c where c.expiresAt < :now");
        verify(q, times(3)).setParameter("now", NOW);
        verify(txManager, times(1)).getTransaction(any());
        verify(txManager, times(1)).commit(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void 사용자_하드삭제는_30일_cutoff와_200건_제한으로_조회한다() {
        UserCleanupService service = service(true);
        TypedQuery<String> select = mock(TypedQuery.class, RETURNS_SELF);
        when(select.getResultList()).thenReturn(List.of());
        when(em.createQuery(anyString(), org.mockito.ArgumentMatchers.<Class<String>>any())).thenReturn(select);

        service.hardDeleteExpiredUsers();

        verify(select).setParameter("cutoff", NOW.minusSeconds(30L * 24 * 60 * 60));
        verify(select).setMaxResults(200);
        verify(txManager, never()).getTransaction(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void 한_사용자_삭제가_실패해도_롤백하고_다음_사용자를_계속_처리한다() {
        UserCleanupService service = service(true);
        TypedQuery<String> select = mock(TypedQuery.class, RETURNS_SELF);
        when(select.getResultList()).thenReturn(List.of("u1", "u2"));
        when(em.createQuery(anyString(), org.mockito.ArgumentMatchers.<Class<String>>any())).thenReturn(select);

        Query ok = mock(Query.class, RETURNS_SELF);
        when(ok.executeUpdate()).thenReturn(1);
        Query planDelete = mock(Query.class, RETURNS_SELF);
        when(planDelete.executeUpdate()).thenThrow(new IllegalStateException("boom")).thenReturn(1);
        when(em.createQuery(anyString())).thenReturn(ok);
        when(em.createQuery(startsWith("delete from Plan"))).thenReturn(planDelete);

        service.hardDeleteExpiredUsers();

        verify(txManager, times(2)).getTransaction(any());
        verify(txManager, times(1)).rollback(any());
        verify(txManager, times(1)).commit(any());
        // user delete only reached for u2 (u1 failed on the Plan delete, before the User delete)
        verify(em, times(1)).createQuery("delete from User u where u.id = :id");
        verify(ok, times(3)).setParameter("id", "u2");
        verify(ok, times(2)).setParameter("id", "u1"); // reset + refresh deletes ran before the Plan delete failed
    }
}
