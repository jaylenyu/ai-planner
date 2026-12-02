package us.dateplanner.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import us.dateplanner.common.ApiException;
import us.dateplanner.common.SubscriptionAccess;
import us.dateplanner.config.AppProperties;
import us.dateplanner.entity.User;
import us.dateplanner.entity.Workspace;
import us.dateplanner.entity.WorkspaceInvite;
import us.dateplanner.entity.WorkspaceMember;
import us.dateplanner.notification.NotificationService;
import us.dateplanner.repository.PlanItemRepository;
import us.dateplanner.repository.PlanRepository;
import us.dateplanner.repository.UserRepository;
import us.dateplanner.repository.WorkspaceInviteRepository;
import us.dateplanner.repository.WorkspaceMemberRepository;
import us.dateplanner.repository.WorkspaceRepository;
import us.dateplanner.workspace.dto.CreateWorkspaceRequest;

/** Port of workspace.service.spec.ts (2 cases) plus extra guard cases. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class WorkspaceServiceTest {

    @Mock WorkspaceRepository workspaces;
    @Mock WorkspaceMemberRepository members;
    @Mock WorkspaceInviteRepository invites;
    @Mock PlanRepository plans;
    @Mock PlanItemRepository planItems;
    @Mock UserRepository users;
    @Mock SubscriptionAccess subscriptionAccess;
    @Mock WorkspaceInviteMailer mailer;
    @Mock NotificationService notificationService;

    WorkspaceService service;

    @BeforeEach
    void setUp() {
        AppProperties props = mock(AppProperties.class);
        when(props.frontendUrl()).thenReturn("http://localhost:3000");
        service = new WorkspaceService(workspaces, members, invites, plans, planItems, users, subscriptionAccess,
                mailer, notificationService, props, new TransactionTemplate(mock(PlatformTransactionManager.class)));
    }

    private static void assertStatus(Throwable t, HttpStatus status) {
        assertThat(t).isInstanceOf(ApiException.class);
        assertThat(((ApiException) t).getStatus()).isEqualTo(status);
    }

    private static Workspace workspace() {
        Workspace w = new Workspace();
        w.setId("ws-1");
        w.setOwnerId("owner-1");
        w.setName("우리 일정");
        return w;
    }

    private static WorkspaceMember member(String id, String userId, String role, String email) {
        WorkspaceMember m = new WorkspaceMember();
        m.setId(id);
        m.setWorkspaceId("ws-1");
        m.setUserId(userId);
        m.setRole(role);
        User u = new User();
        u.setId(userId);
        u.setEmail(email);
        m.setUser(u);
        return m;
    }

    private WorkspaceInvite pendingInvite() {
        WorkspaceInvite invite = new WorkspaceInvite();
        invite.setId("invite-1");
        invite.setWorkspaceId("ws-1");
        invite.setEmail("guest@example.com");
        invite.setStatus("pending");
        invite.setExpiresAt(Instant.now().plusSeconds(3600));
        invite.setWorkspace(workspace());
        return invite;
    }

    @Test
    void 구독_접근이_없으면_워크스페이스_생성을_막는다() {
        when(subscriptionAccess.hasAccess("user-1")).thenReturn(false);

        assertThatThrownBy(() -> service.create("user-1", new CreateWorkspaceRequest("우리 일정")))
                .satisfies(t -> assertStatus(t, HttpStatus.FORBIDDEN))
                .hasMessage("커플 플랜 구독이 필요합니다.");
    }

    @Test
    void 초대는_사용자_또는_워크스페이스별_일일_한도를_넘으면_429이고_메일을_보내지_않는다() {
        when(subscriptionAccess.hasAccess(anyString())).thenReturn(true);
        WorkspaceMember owner = member("m1", "owner-1", "owner", "o@x.com");
        owner.setWorkspace(workspace());
        when(members.findByUserIdAndWorkspaceId("owner-1", "ws-1")).thenReturn(Optional.of(owner));
        when(members.findByWorkspaceIdOrderByJoinedAtAsc("ws-1")).thenReturn(List.of(owner));
        var dto = new us.dateplanner.workspace.dto.InviteWorkspaceRequest("guest@example.com");

        when(invites.countByInviterIdAndCreatedAtAfter(org.mockito.ArgumentMatchers.eq("owner-1"), any()))
                .thenReturn((long) WorkspaceService.MAX_INVITES_PER_DAY);
        assertThatThrownBy(() -> service.invite("owner-1", "ws-1", dto))
                .satisfies(t -> assertStatus(t, HttpStatus.TOO_MANY_REQUESTS));

        when(invites.countByInviterIdAndCreatedAtAfter(org.mockito.ArgumentMatchers.eq("owner-1"), any())).thenReturn(0L);
        when(invites.countByWorkspaceIdAndCreatedAtAfter(org.mockito.ArgumentMatchers.eq("ws-1"), any()))
                .thenReturn((long) WorkspaceService.MAX_INVITES_PER_DAY);
        assertThatThrownBy(() -> service.invite("owner-1", "ws-1", dto))
                .satisfies(t -> assertStatus(t, HttpStatus.TOO_MANY_REQUESTS));

        verify(invites, org.mockito.Mockito.never()).saveAndFlush(any());
        org.mockito.Mockito.verifyNoInteractions(mailer);
    }

    @Test
    void join은_유효한_초대면_멤버를_추가한다() {
        WorkspaceInvite invite = pendingInvite();
        when(subscriptionAccess.hasAccess("owner-1")).thenReturn(true);
        when(invites.findByToken("token-123")).thenReturn(Optional.of(invite));
        User guest = new User();
        guest.setId("user-2");
        guest.setEmail("guest@example.com");
        when(users.findById("user-2")).thenReturn(Optional.of(guest));

        WorkspaceMember joined = member("m2", "user-2", "member", "guest@example.com");
        joined.setWorkspace(workspace());
        // first lookup: not a member yet; after joining: the new membership
        when(members.findByUserId("user-2")).thenReturn(Optional.empty(), Optional.of(joined));
        when(members.findByWorkspaceIdOrderByJoinedAtAsc("ws-1")).thenReturn(
                List.of(member("m1", "owner-1", "owner", "owner@example.com")),
                List.of(member("m1", "owner-1", "owner", "owner@example.com"), joined));

        var result = service.join("user-2", "token-123");

        verify(members).saveAndFlush(any(WorkspaceMember.class));
        verify(invites).saveAndFlush(invite);
        assertThat(invite.getStatus()).isEqualTo("accepted");
        assertThat(invite.getAcceptedAt()).isNotNull();
        verify(notificationService).create(anyString(), org.mockito.ArgumentMatchers.eq("workspace_joined"), any());
        assertThat(result.workspace().id()).isEqualTo("ws-1");
        assertThat(result.role()).isEqualTo("member");
        assertThat(result.workspace().members()).hasSize(2);
    }

    @Test
    void join은_다른_이메일_계정이면_403() {
        when(subscriptionAccess.hasAccess("owner-1")).thenReturn(true);
        when(invites.findByToken("t")).thenReturn(Optional.of(pendingInvite()));
        User other = new User();
        other.setId("user-3");
        other.setEmail("other@example.com");
        when(users.findById("user-3")).thenReturn(Optional.of(other));

        assertThatThrownBy(() -> service.join("user-3", "t"))
                .satisfies(t -> assertStatus(t, HttpStatus.FORBIDDEN))
                .hasMessage("초대받은 이메일과 로그인 계정이 다릅니다.");
    }

    @Test
    void join은_만료된_초대면_400() {
        WorkspaceInvite expired = pendingInvite();
        expired.setExpiresAt(Instant.now().minusSeconds(1));
        when(subscriptionAccess.hasAccess("owner-1")).thenReturn(true);
        when(invites.findByToken("t")).thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> service.join("user-2", "t"))
                .satisfies(t -> assertStatus(t, HttpStatus.BAD_REQUEST))
                .hasMessage("초대가 만료되었습니다.");
    }

    @Test
    void join은_없는_토큰이면_404() {
        when(invites.findByToken("nope")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.join("user-2", "nope"))
                .satisfies(t -> assertStatus(t, HttpStatus.NOT_FOUND))
                .hasMessage("유효한 초대를 찾을 수 없습니다.");
    }
}
