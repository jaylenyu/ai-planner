package us.dateplanner.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import us.dateplanner.ai.AiService;
import us.dateplanner.ai.model.DiversityHistory;
import us.dateplanner.ai.model.PipelineResult;
import us.dateplanner.ai.model.ScheduleItem;
import us.dateplanner.category.CategoryService;
import us.dateplanner.category.dto.CreateCategoryRequest;
import us.dateplanner.common.ApiException;
import us.dateplanner.entity.User;
import us.dateplanner.notification.NotificationService;
import us.dateplanner.plan.PlanConflictException;
import us.dateplanner.plan.PlanService;
import us.dateplanner.plan.dto.CreatePlanItemRequest;
import us.dateplanner.plan.dto.CreatePlanMemoRequest;
import us.dateplanner.plan.dto.GeneratePlanRequest;
import us.dateplanner.plan.dto.PlanResponse;
import us.dateplanner.plan.dto.UpdatePlanRequest;
import us.dateplanner.repository.UserRepository;
import us.dateplanner.workspace.WorkspaceService;
import us.dateplanner.workspace.dto.CreateWorkspaceRequest;
import us.dateplanner.workspace.dto.InviteWorkspaceRequest;

/**
 * Runs the real services/repositories against PostgreSQL (Flyway baseline): JPQL/native queries, optimistic
 * updatedAt checks, order renumbering, workspace share/dissolve and N+1 protection.
 * Uses TEST_DATABASE_URL if set, else Testcontainers; skipped when neither is available.
 */
@SpringBootTest(properties = {
    "app.jwt.secret=test-secret-test-secret-test-secret-123456",
    "spring.jpa.properties.hibernate.generate_statistics=true",
})
@EnabledIf("dbAvailable")
class DomainFlowIT {

    private static final String EXTERNAL_URL = System.getenv("TEST_DATABASE_URL");
    private static PostgreSQLContainer<?> container;

    static boolean dbAvailable() {
        return EXTERNAL_URL != null || DockerClientFactory.instance().isDockerAvailable();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        if (EXTERNAL_URL != null) {
            registry.add("spring.datasource.url", () -> EXTERNAL_URL);
            registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DATABASE_USER", "postgres"));
            registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", ""));
            return;
        }
        container = new PostgreSQLContainer<>("postgres:16-alpine");
        container.start();
        registry.add("spring.datasource.url", container::getJdbcUrl);
        registry.add("spring.datasource.username", container::getUsername);
        registry.add("spring.datasource.password", container::getPassword);
    }

    @MockitoBean AiService aiService;

    @Autowired PlanService planService;
    @Autowired CategoryService categoryService;
    @Autowired WorkspaceService workspaceService;
    @Autowired NotificationService notificationService;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManagerFactory emf;

    private User user(String prefix) {
        User u = new User();
        u.setEmail(prefix + "-" + UUID.randomUUID() + "@example.com");
        u.setNickname(prefix);
        return users.saveAndFlush(u);
    }

    private void subscribe(String userId) {
        jdbc.update("INSERT INTO \"Subscription\" (\"id\", \"userId\", \"status\", \"updatedAt\") VALUES (?, ?, 'active', now())",
                UUID.randomUUID().toString(), userId);
    }

    private static ScheduleItem scheduleItem(int order, String name) {
        ScheduleItem s = new ScheduleItem();
        s.order = order;
        s.name = name;
        s.lat = 37.5;
        s.lng = 127.0;
        s.type = "restaurant";
        s.time = "1" + order + ":00";
        s.address = "서울";
        s.source = "naver";
        s.distanceFromPrev = order == 1 ? null : 0.5;
        return s;
    }

    private String generatePersonal(String userId, String rawInput) {
        when(aiService.runPipeline(any(), any(), nullable(DiversityHistory.class))).thenReturn(new PipelineResult("요약", List.of(
                scheduleItem(1, "A"), scheduleItem(2, "B"), scheduleItem(3, "C")), List.of(), 120, List.of(), 0.001));
        return planService.generate(userId, new GeneratePlanRequest(rawInput, "date", null)).planId();
    }

    @Test
    void 개인_플랜_생성_조회_수정_아이템_삭제시_order_재번호() {
        User u = user("solo");
        String planId = generatePersonal(u.getId(), "홍대에서 데이트 하고 싶어");

        PlanResponse plan = planService.get(u.getId(), planId);
        assertThat(plan.items()).extracting(PlanResponse.Item::order).containsExactly(1, 2, 3);
        assertThat(plan.user().email()).isEqualTo(u.getEmail());
        assertThat(plan.workspace()).isNull();
        assertThat(plan.memos()).isEmpty();

        // stale updatedAt -> 409 with the current plan; fresh one succeeds and bumps updatedAt
        assertThatThrownBy(() -> planService.deleteItem(u.getId(), planId, plan.items().get(1).id(), "2020-01-01T00:00:00.000Z"))
                .isInstanceOfSatisfying(PlanConflictException.class, e -> assertThat(e.getCurrentPlan().id()).isEqualTo(planId));

        PlanResponse afterDelete = planService.deleteItem(u.getId(), planId, plan.items().get(1).id(), plan.updatedAt().toString());
        assertThat(afterDelete.items()).extracting(PlanResponse.Item::name).containsExactly("A", "C");
        assertThat(afterDelete.items()).extracting(PlanResponse.Item::order).containsExactly(1, 2);
        assertThat(afterDelete.updatedAt()).isAfter(plan.updatedAt());

        PlanResponse afterAdd = planService.addItem(u.getId(), planId, new CreatePlanItemRequest(
                afterDelete.updatedAt().toString(), "D", "cafe", "20:00", "서울", 37.1, 127.1, null, null, 1.5));
        assertThat(afterAdd.items()).extracting(PlanResponse.Item::order).containsExactly(1, 2, 3);
        assertThat(afterAdd.items().get(2).name()).isEqualTo("D");
    }

    @Test
    void 카테고리_지정_필터와_다른_사용자_접근_차단() {
        User u = user("cat");
        User stranger = user("stranger");
        String planId = generatePersonal(u.getId(), "강남에서 데이트 하고 싶어");
        var category = categoryService.create(u.getId(), new CreateCategoryRequest(" 기념일 ", null));
        assertThat(category.name()).isEqualTo("기념일");
        assertThat(category.color()).isEqualTo("#6366f1");
        assertThatThrownBy(() -> categoryService.create(u.getId(), new CreateCategoryRequest("기념일", "#000000")))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo("이미 존재하는 카테고리 이름입니다."));

        PlanResponse current = planService.get(u.getId(), planId);
        UpdatePlanRequest update = new UpdatePlanRequest();
        update.setUpdatedAt(current.updatedAt().toString());
        update.setCategoryId(category.id());
        update.setSummary(null);
        PlanResponse updated = planService.update(u.getId(), planId, update);
        assertThat(updated.category().name()).isEqualTo("기념일");
        assertThat(updated.summary()).isNull();

        assertThat(planService.list(u.getId(), category.id(), null)).extracting(PlanResponse.ListRow::id).containsExactly(planId);
        assertThat(planService.list(u.getId(), "no-such-category", "personal")).isEmpty();
        assertThatThrownBy(() -> planService.get(stranger.getId(), planId))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo("플랜을 찾을 수 없습니다."));

        assertThat(planService.delete(u.getId(), planId)).containsEntry("deleted", true);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM \"PlanItem\" WHERE \"planId\" = ?", Integer.class, planId)).isZero();
    }

    @Test
    void list는_플랜_수와_무관하게_쿼리_수가_일정하다() {
        User u = user("nplus1");
        for (int i = 0; i < 5; i++) generatePersonal(u.getId(), "N+1 확인용 입력 " + i);

        SessionFactory sf = emf.unwrap(SessionFactory.class);
        sf.getStatistics().clear();
        List<PlanResponse.ListRow> rows = planService.list(u.getId(), null, null);
        long statements = sf.getStatistics().getPrepareStatementCount();

        assertThat(rows).hasSize(5);
        assertThat(rows.get(0).items()).hasSize(3);
        assertThat(statements).isEqualTo(2); // plans (+category/workspace/user via entity graph) and one items query
    }

    @Test
    void 커플_플랜_공유_메모_알림_해체_전체_흐름() {
        User owner = user("owner");
        User guest = user("guest");
        subscribe(owner.getId());

        var created = workspaceService.create(owner.getId(), new CreateWorkspaceRequest(null));
        assertThat(created.role()).isEqualTo("owner");
        assertThat(created.workspace().name()).isEqualTo("우리 일정");
        String wsId = created.workspace().id();
        assertThatThrownBy(() -> workspaceService.create(owner.getId(), new CreateWorkspaceRequest("again")))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo("이미 참여 중인 커플 플랜이 있습니다."));
        assertThat(workspaceService.getMine(guest.getId()).workspace()).isNull();

        var invited = workspaceService.invite(owner.getId(), wsId, new InviteWorkspaceRequest(guest.getEmail().toUpperCase()));
        assertThat(invited.invite().email()).isEqualTo(guest.getEmail());
        assertThat(invited.invite().status()).isEqualTo("pending");
        String token = invited.invite().token();
        assertThat(token).hasSize(48);
        assertThat(invited.inviteUrl()).endsWith("/workspace/join/" + token);
        assertThat(workspaceService.getMine(owner.getId()).workspace().invites()).hasSize(1);
        // the guest has a registered account -> in-app notification
        assertThat(notificationService.listUnread(guest.getId())).extracting(n -> n.type()).containsExactly("invite_received");

        var joined = workspaceService.join(guest.getId(), token);
        assertThat(joined.role()).isEqualTo("member");
        assertThat(joined.workspace().members()).hasSize(2);
        assertThat(joined.workspace().invites()).isEmpty();
        assertThatThrownBy(() -> workspaceService.join(guest.getId(), token)).isInstanceOf(ApiException.class);
        assertThat(notificationService.listUnread(owner.getId())).extracting(n -> n.type()).contains("workspace_joined");

        // owner shares a personal plan; the partner sees it and is notified
        String planId = generatePersonal(owner.getId(), "공유할 데이트 플랜 입력");
        PlanResponse personal = planService.get(owner.getId(), planId);
        assertThatThrownBy(() -> planService.get(guest.getId(), planId)).isInstanceOf(ApiException.class);
        PlanResponse shared = planService.share(owner.getId(), planId, personal.updatedAt().toString());
        assertThat(shared.workspaceId()).isEqualTo(wsId);
        assertThat(shared.workspace().ownerId()).isEqualTo(owner.getId());
        assertThat(planService.get(guest.getId(), planId).id()).isEqualTo(planId);
        assertThat(planService.list(guest.getId(), null, "shared")).extracting(PlanResponse.ListRow::id).containsExactly(planId);
        assertThat(planService.list(guest.getId(), null, "personal")).isEmpty();
        assertThat(notificationService.listUnread(guest.getId())).extracting(n -> n.type()).contains("plan_shared");
        assertThatThrownBy(() -> planService.share(owner.getId(), planId, shared.updatedAt().toString()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo("이미 커플 플랜에 공유된 일정입니다."));

        // memos
        var memo = planService.createMemo(guest.getId(), planId, new CreatePlanMemoRequest("  좋아요  "));
        assertThat(memo.content()).isEqualTo("좋아요");
        assertThat(memo.author().id()).isEqualTo(guest.getId());
        assertThat(planService.listMemos(owner.getId(), planId)).hasSize(1);
        assertThatThrownBy(() -> planService.deleteMemo(owner.getId(), planId, memo.id())).isInstanceOf(ApiException.class);
        assertThat(planService.deleteMemo(guest.getId(), planId, memo.id())).containsEntry("deleted", true);

        // unread -> read
        var unread = notificationService.listUnread(guest.getId());
        assertThat(notificationService.markRead(guest.getId(), unread.get(0).id())).containsEntry("updated", true);
        assertThatThrownBy(() -> notificationService.markRead(owner.getId(), unread.get(1).id())).isInstanceOf(ApiException.class);
        notificationService.markAllRead(guest.getId());
        assertThat(notificationService.listUnread(guest.getId())).isEmpty();

        // dissolve: the plan is detached, the partner keeps a personal copy with its items
        assertThatThrownBy(() -> workspaceService.dissolve(guest.getId(), wsId)).isInstanceOf(ApiException.class);
        assertThat(workspaceService.dissolve(owner.getId(), wsId)).containsEntry("deleted", true);
        assertThat(workspaceService.getMine(owner.getId()).workspace()).isNull();
        assertThat(workspaceService.getMine(guest.getId()).workspace()).isNull();
        assertThat(planService.get(owner.getId(), planId).workspaceId()).isNull();
        List<PlanResponse.ListRow> guestPlans = planService.list(guest.getId(), null, null);
        assertThat(guestPlans).hasSize(1);
        assertThat(guestPlans.get(0).workspaceId()).isNull();
        assertThat(guestPlans.get(0).items()).extracting(PlanResponse.Item::name).containsExactly("A", "B", "C");
        assertThat(guestPlans.get(0).updatedAt()).isBeforeOrEqualTo(Instant.now());
    }

    @Test
    void 구독이_없으면_워크스페이스_생성이_403() {
        User u = user("nosub");
        assertThatThrownBy(() -> workspaceService.create(u.getId(), new CreateWorkspaceRequest("x")))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo("커플 플랜 구독이 필요합니다."));
    }
}
