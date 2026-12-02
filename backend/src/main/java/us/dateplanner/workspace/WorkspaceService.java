package us.dateplanner.workspace;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import us.dateplanner.common.ApiException;
import us.dateplanner.common.SubscriptionAccess;
import us.dateplanner.config.AppProperties;
import us.dateplanner.entity.Plan;
import us.dateplanner.entity.PlanItem;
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
import us.dateplanner.workspace.dto.InviteWorkspaceRequest;
import us.dateplanner.workspace.dto.WorkspaceResponse;

@Service
public class WorkspaceService {

    private static final int WORKSPACE_MEMBER_LIMIT = 2;
    private static final long INVITE_TTL_DAYS = 7;
    static final int MAX_INVITES_PER_DAY = 10;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final WorkspaceRepository workspaces;
    private final WorkspaceMemberRepository members;
    private final WorkspaceInviteRepository invites;
    private final PlanRepository plans;
    private final PlanItemRepository planItems;
    private final UserRepository users;
    private final SubscriptionAccess subscriptionAccess;
    private final WorkspaceInviteMailer mailer;
    private final NotificationService notificationService;
    private final AppProperties props;
    private final TransactionTemplate tx;

    public WorkspaceService(
            WorkspaceRepository workspaces,
            WorkspaceMemberRepository members,
            WorkspaceInviteRepository invites,
            PlanRepository plans,
            PlanItemRepository planItems,
            UserRepository users,
            SubscriptionAccess subscriptionAccess,
            WorkspaceInviteMailer mailer,
            NotificationService notificationService,
            AppProperties props,
            TransactionTemplate tx) {
        this.workspaces = workspaces;
        this.members = members;
        this.invites = invites;
        this.plans = plans;
        this.planItems = planItems;
        this.users = users;
        this.subscriptionAccess = subscriptionAccess;
        this.mailer = mailer;
        this.notificationService = notificationService;
        this.props = props;
        this.tx = tx;
    }

    private void assertPaidAccess(String userId) {
        if (!subscriptionAccess.hasAccess(userId)) {
            throw ApiException.forbidden("커플 플랜 구독이 필요합니다.");
        }
    }

    /** workspace + members(user) + pending, unexpired invites (3 queries). */
    private WorkspaceResponse load(Workspace workspace) {
        List<WorkspaceMember> workspaceMembers = members.findByWorkspaceIdOrderByJoinedAtAsc(workspace.getId());
        List<WorkspaceInvite> pending = invites.findByWorkspaceIdAndStatusAndExpiresAtAfterOrderByCreatedAtDesc(
                workspace.getId(), "pending", Instant.now());
        return WorkspaceResponse.of(workspace, workspaceMembers, pending);
    }

    private WorkspaceResponse.Mine findMine(String userId) {
        return members.findByUserId(userId)
                .map(m -> new WorkspaceResponse.Mine(load(m.getWorkspace()), m.getRole()))
                .orElse(null);
    }

    public WorkspaceResponse.Mine getMine(String userId) {
        WorkspaceResponse.Mine mine = findMine(userId);
        return mine != null ? mine : new WorkspaceResponse.Mine(null, null);
    }

    public WorkspaceResponse.Mine create(String userId, CreateWorkspaceRequest dto) {
        assertPaidAccess(userId);
        if (members.findByUserId(userId).isPresent()) {
            throw ApiException.conflict("이미 참여 중인 커플 플랜이 있습니다.");
        }

        String requested = dto.name() == null ? "" : dto.name().trim();
        Workspace workspace = tx.execute(status -> {
            Workspace w = new Workspace();
            w.setOwnerId(userId);
            w.setName(requested.isEmpty() ? "우리 일정" : requested);
            Workspace saved = workspaces.saveAndFlush(w);

            WorkspaceMember owner = new WorkspaceMember();
            owner.setWorkspaceId(saved.getId());
            owner.setUserId(userId);
            owner.setRole("owner");
            members.saveAndFlush(owner);
            return saved;
        });

        return new WorkspaceResponse.Mine(load(workspace), "owner");
    }

    private WorkspaceMember getMembership(String userId, String workspaceId) {
        return members.findByUserIdAndWorkspaceId(userId, workspaceId)
                .orElseThrow(() -> ApiException.notFound("커플 플랜을 찾을 수 없습니다."));
    }

    public WorkspaceResponse.Invited invite(String userId, String workspaceId, InviteWorkspaceRequest dto) {
        assertPaidAccess(userId);
        WorkspaceMember membership = getMembership(userId, workspaceId);
        if (!"owner".equals(membership.getRole())) {
            throw ApiException.forbidden("초대는 플랜 오너만 할 수 있습니다.");
        }

        List<WorkspaceMember> workspaceMembers = members.findByWorkspaceIdOrderByJoinedAtAsc(workspaceId);
        if (workspaceMembers.size() >= WORKSPACE_MEMBER_LIMIT) {
            throw ApiException.badRequest("커플 플랜은 최대 2명까지 참여할 수 있습니다.");
        }

        // Daily invite cap (each invite can send a mail): per inviter and per workspace, counted from the DB so
        // it survives restarts and needs no extra in-memory state.
        Instant dayAgo = Instant.now().minus(1, ChronoUnit.DAYS);
        if (invites.countByInviterIdAndCreatedAtAfter(userId, dayAgo) >= MAX_INVITES_PER_DAY
                || invites.countByWorkspaceIdAndCreatedAtAfter(workspaceId, dayAgo) >= MAX_INVITES_PER_DAY) {
            throw ApiException.tooManyRequests("하루에 보낼 수 있는 초대 수를 초과했어요. 내일 다시 시도해 주세요.");
        }

        String email = dto.email().trim().toLowerCase();
        boolean ownEmail = workspaceMembers.stream()
                .anyMatch(m -> m.getUser() != null && m.getUser().getEmail() != null
                        && m.getUser().getEmail().toLowerCase().equals(email));
        if (ownEmail) {
            throw ApiException.badRequest("본인 이메일은 초대할 수 없습니다.");
        }

        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        String token = HexFormat.of().formatHex(bytes);

        WorkspaceInvite invite = new WorkspaceInvite();
        invite.setWorkspaceId(workspaceId);
        invite.setInviterId(userId);
        invite.setEmail(email);
        invite.setToken(token);
        invite.setExpiresAt(Instant.now().plus(INVITE_TTL_DAYS, ChronoUnit.DAYS));
        WorkspaceInvite saved = invites.saveAndFlush(invite);

        String frontendUrl = props.frontendUrl() == null || props.frontendUrl().isBlank()
                ? "http://localhost:3000"
                : props.frontendUrl().trim();
        String inviteUrl = frontendUrl + "/workspace/join/" + token;

        User invitedUser = users.findByEmail(email).orElse(null);
        // Always mail non-users; existing users only if they enabled email notifications.
        boolean shouldSendEmail = invitedUser == null || Boolean.TRUE.equals(invitedUser.getEmailNotificationsEnabled());
        if (shouldSendEmail) {
            try {
                mailer.sendWorkspaceInvite(email, membership.getWorkspace().getName(), inviteUrl);
            } catch (RuntimeException ignored) {
                // Email config can be absent in local/dev. The invite URL is still returned.
            }
        }
        if (invitedUser != null && invitedUser.getId() != null) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("workspaceId", workspaceId);
            payload.put("workspaceName", membership.getWorkspace().getName());
            payload.put("inviteUrl", inviteUrl);
            notificationService.create(invitedUser.getId(), "invite_received", payload);
        }

        return new WorkspaceResponse.Invited(WorkspaceResponse.Invite.of(saved), inviteUrl);
    }

    public WorkspaceResponse.Mine join(String userId, String token) {
        WorkspaceInvite invite = invites.findByToken(token).orElse(null);
        if (invite == null || !"pending".equals(invite.getStatus())) {
            throw ApiException.notFound("유효한 초대를 찾을 수 없습니다.");
        }
        Workspace workspace = invite.getWorkspace();

        if (!subscriptionAccess.hasAccess(workspace.getOwnerId())) {
            throw ApiException.forbidden("커플 플랜 구독이 활성 상태가 아닙니다.");
        }
        if (!invite.getExpiresAt().isAfter(Instant.now())) {
            throw ApiException.badRequest("초대가 만료되었습니다.");
        }

        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("사용자를 찾을 수 없습니다."));
        if (user.getEmail() == null || !user.getEmail().equalsIgnoreCase(invite.getEmail())) {
            throw ApiException.forbidden("초대받은 이메일과 로그인 계정이 다릅니다.");
        }

        WorkspaceMember existing = members.findByUserId(userId).orElse(null);
        if (existing != null) {
            if (existing.getWorkspaceId().equals(invite.getWorkspaceId())) {
                return new WorkspaceResponse.Mine(load(existing.getWorkspace()), existing.getRole());
            }
            throw ApiException.conflict("이미 다른 커플 플랜에 참여 중입니다.");
        }

        if (members.findByWorkspaceIdOrderByJoinedAtAsc(invite.getWorkspaceId()).size() >= WORKSPACE_MEMBER_LIMIT) {
            throw ApiException.badRequest("커플 플랜 인원이 이미 가득 찼습니다.");
        }

        tx.executeWithoutResult(status -> {
            WorkspaceMember member = new WorkspaceMember();
            member.setWorkspaceId(invite.getWorkspaceId());
            member.setUserId(userId);
            member.setRole("member");
            members.saveAndFlush(member);

            invite.setStatus("accepted");
            invite.setAcceptedAt(Instant.now());
            invites.saveAndFlush(invite);
        });

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("workspaceId", invite.getWorkspaceId());
        payload.put("workspaceName", workspace.getName());
        payload.put("userEmail", user.getEmail());
        notificationService.create(workspace.getOwnerId(), "workspace_joined", payload);

        return getMine(userId);
    }

    public Map<String, Object> dissolve(String userId, String workspaceId) {
        WorkspaceMember membership = getMembership(userId, workspaceId);
        if (!"owner".equals(membership.getRole())) {
            throw ApiException.forbidden("커플 플랜 해체는 플랜 오너만 할 수 있습니다.");
        }

        List<Plan> sharedPlans = plans.findByWorkspaceId(workspaceId);
        Map<String, List<PlanItem>> itemsByPlan = sharedPlans.isEmpty()
                ? Map.of()
                : planItems.findByPlanIdInOrderByOrderAsc(sharedPlans.stream().map(Plan::getId).toList()).stream()
                        .collect(Collectors.groupingBy(PlanItem::getPlanId));
        List<String> memberIds = members.findByWorkspaceIdOrderByJoinedAtAsc(workspaceId).stream()
                .map(WorkspaceMember::getUserId)
                .toList();

        // Every member keeps a personal copy of the shared plans they did not author; then the workspace goes away.
        tx.executeWithoutResult(status -> {
            for (Plan plan : sharedPlans) {
                for (String memberId : memberIds) {
                    if (memberId.equals(plan.getUserId())) continue;
                    Plan copy = new Plan();
                    copy.setUserId(memberId);
                    copy.setRawInput(plan.getRawInput());
                    copy.setMode(plan.getMode());
                    copy.setSummary(plan.getSummary());
                    Plan saved = plans.saveAndFlush(copy);

                    List<PlanItem> copies = new ArrayList<>();
                    for (PlanItem item : itemsByPlan.getOrDefault(plan.getId(), List.of())) {
                        PlanItem c = new PlanItem();
                        c.setPlanId(saved.getId());
                        c.setOrder(item.getOrder());
                        c.setName(item.getName());
                        c.setLat(item.getLat());
                        c.setLng(item.getLng());
                        c.setType(item.getType());
                        c.setTime(item.getTime());
                        c.setAddress(item.getAddress());
                        c.setLink(item.getLink());
                        c.setSource(item.getSource());
                        c.setDistanceFromPrev(item.getDistanceFromPrev());
                        copies.add(c);
                    }
                    planItems.saveAll(copies);
                }
            }
            plans.detachFromWorkspace(workspaceId, Instant.now());
            workspaces.deleteWorkspaceById(workspaceId);
        });

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("workspaceName", membership.getWorkspace().getName());
        notificationService.createMany(memberIds.stream().filter(id -> !id.equals(userId)).toList(), "workspace_dissolved", payload);

        return Map.of("deleted", true);
    }
}
