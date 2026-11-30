package us.dateplanner.plan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import us.dateplanner.ai.AiService;
import us.dateplanner.ai.model.DiversityHistory;
import us.dateplanner.ai.model.PipelineResult;
import us.dateplanner.common.ApiException;
import us.dateplanner.common.SubscriptionAccess;
import us.dateplanner.entity.Category;
import us.dateplanner.entity.Plan;
import us.dateplanner.entity.PlanItem;
import us.dateplanner.entity.User;
import us.dateplanner.entity.Workspace;
import us.dateplanner.entity.WorkspaceMember;
import us.dateplanner.notification.NotificationService;
import us.dateplanner.plan.dto.CreatePlanMemoRequest;
import us.dateplanner.plan.dto.GeneratePlanRequest;
import us.dateplanner.plan.dto.PlanResponse;
import us.dateplanner.plan.dto.UpdatePlanRequest;
import us.dateplanner.repository.CategoryRepository;
import us.dateplanner.repository.PlanItemRepository;
import us.dateplanner.repository.PlanMemoRepository;
import us.dateplanner.repository.PlanRepository;
import us.dateplanner.repository.UserRepository;
import us.dateplanner.repository.WorkspaceMemberRepository;

/** Port of plan.service.spec.ts (11 cases). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PlanServiceTest {

    @Mock PlanRepository plans;
    @Mock PlanItemRepository planItems;
    @Mock PlanMemoRepository planMemos;
    @Mock CategoryRepository categories;
    @Mock WorkspaceMemberRepository members;
    @Mock UserRepository users;
    @Mock AiService aiService;
    @Mock SubscriptionAccess subscriptionAccess;
    @Mock NotificationService notificationService;
    @Mock ApiBudgetTracker apiBudgetTracker;

    PlanService service;

    static final Instant T = Instant.parse("2026-04-16T00:00:00.000Z");

    @BeforeEach
    void setUp() {
        service = new PlanService(plans, planItems, planMemos, categories, members, users, aiService,
                subscriptionAccess, notificationService, apiBudgetTracker,
                new TransactionTemplate(mock(PlatformTransactionManager.class)));
    }

    private Plan personalPlan() {
        Plan p = new Plan();
        p.setId("plan-1");
        p.setUserId("user-1");
        p.setWorkspaceId(null);
        p.setCategoryId("cat-1");
        p.setSummary("old");
        p.setRawInput("x");
        p.setMode("date");
        p.setUpdatedAt(T);
        Category c = new Category();
        c.setId("cat-1");
        c.setName("데이트");
        c.setColor("#f97316");
        p.setCategory(c);
        User u = new User();
        u.setId("user-1");
        u.setEmail("test@example.com");
        p.setUser(u);
        return p;
    }

    private Plan sharedPlan() {
        Plan p = personalPlan();
        p.setWorkspaceId("workspace-1");
        p.setCategoryId(null);
        p.setCategory(null);
        Workspace w = new Workspace();
        w.setId("workspace-1");
        w.setName("우리 일정");
        w.setOwnerId("user-1");
        p.setWorkspace(w);
        return p;
    }

    private WorkspaceMember membership() {
        Workspace w = new Workspace();
        w.setId("workspace-1");
        w.setName("우리 일정");
        w.setOwnerId("user-1");
        WorkspaceMember m = new WorkspaceMember();
        m.setId("member-1");
        m.setUserId("user-1");
        m.setWorkspaceId("workspace-1");
        m.setRole("owner");
        m.setWorkspace(w);
        return m;
    }

    private static void assertStatus(Throwable t, HttpStatus status) {
        assertThat(t).isInstanceOf(ApiException.class);
        assertThat(((ApiException) t).getStatus()).isEqualTo(status);
    }

    @Test
    void list는_category_필터를_전달한다() {
        when(plans.listAll("user-1", "cat-1")).thenReturn(List.of());

        service.list("user-1", "cat-1", null);

        verify(plans).listAll("user-1", "cat-1");
    }

    @Test
    void list는_빈_categoryId를_필터없음으로_취급한다() {
        // Nest: `categoryId ? { categoryId } : {}` — "?categoryId=" must not match plans with categoryId = ''.
        when(plans.listAll("user-1", null)).thenReturn(List.of());

        service.list("user-1", "", null);

        verify(plans).listAll("user-1", null);
    }

    @Test
    void list는_scope에_따라_개인_공유_쿼리를_고른다() {
        service.list("user-1", null, "personal");
        service.list("user-1", null, "shared");

        verify(plans).listPersonal("user-1", null);
        verify(plans).listShared("user-1", null);
    }

    @Test
    void update는_stale_updatedAt이면_409를_던진다() {
        when(plans.findAccessibleById("plan-1", "user-1")).thenReturn(Optional.of(personalPlan()));
        when(plans.updateIfUnchanged(eq("plan-1"), eq(Instant.parse("2026-04-15T00:00:00.000Z")), any(), any(), any()))
                .thenReturn(0);
        when(categories.findByIdAndUserId("cat-1", "user-1")).thenReturn(Optional.of(new Category()));

        UpdatePlanRequest dto = new UpdatePlanRequest();
        dto.setUpdatedAt("2026-04-15T00:00:00.000Z");
        dto.setSummary("new");

        assertThatThrownBy(() -> service.update("user-1", "plan-1", dto))
                .isInstanceOfSatisfying(PlanConflictException.class, e -> {
                    assertThat(e.getMessage()).isEqualTo("다른 기기에서 플랜이 수정되었습니다. 다시 불러와주세요.");
                    assertThat(e.getCurrentPlan().id()).isEqualTo("plan-1");
                });
    }

    @Test
    void delete는_없는_플랜이면_404를_던진다() {
        when(plans.findAccessibleById("plan-404", "user-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete("user-1", "plan-404"))
                .satisfies(t -> assertStatus(t, HttpStatus.NOT_FOUND))
                .hasMessage("플랜을 찾을 수 없습니다.");
    }

    @Test
    void share는_개인_일정을_커플_플랜으로_이동하고_카테고리를_비운다() {
        when(plans.findByIdAndUserId("plan-1", "user-1")).thenReturn(Optional.of(personalPlan()));
        when(plans.findAccessibleById("plan-1", "user-1")).thenReturn(Optional.of(sharedPlan()));
        when(members.findByUserId("user-1")).thenReturn(Optional.of(membership()));
        WorkspaceMember other = new WorkspaceMember();
        other.setUserId("user-2");
        when(members.findByWorkspaceIdAndUserIdNot("workspace-1", "user-1")).thenReturn(List.of(other));
        when(plans.shareIfUnchanged(eq("plan-1"), eq("user-1"), eq(T), eq("workspace-1"), any())).thenReturn(1);
        when(subscriptionAccess.hasAccess("user-1")).thenReturn(true);

        PlanResponse result = service.share("user-1", "plan-1", "2026-04-16T00:00:00.000Z");

        verify(plans).shareIfUnchanged(eq("plan-1"), eq("user-1"), eq(T), eq("workspace-1"), any());
        verify(notificationService).createMany(
                List.of("user-2"), "plan_shared", Map.of("planId", "plan-1", "summary", "old", "workspaceName", "우리 일정"));
        assertThat(result.workspaceId()).isEqualTo("workspace-1");
        assertThat(result.categoryId()).isNull();
    }

    @Test
    void share는_이미_공유된_일정이면_400을_던진다() {
        Plan shared = personalPlan();
        shared.setWorkspaceId("workspace-1");
        when(plans.findByIdAndUserId("plan-1", "user-1")).thenReturn(Optional.of(shared));

        assertThatThrownBy(() -> service.share("user-1", "plan-1", "2026-04-16T00:00:00.000Z"))
                .satisfies(t -> assertStatus(t, HttpStatus.BAD_REQUEST))
                .hasMessage("이미 커플 플랜에 공유된 일정입니다.");
    }

    @Test
    void share는_커플_플랜이_없으면_404를_던진다() {
        when(plans.findByIdAndUserId("plan-1", "user-1")).thenReturn(Optional.of(personalPlan()));
        when(members.findByUserId("user-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.share("user-1", "plan-1", "2026-04-16T00:00:00.000Z"))
                .satisfies(t -> assertStatus(t, HttpStatus.NOT_FOUND))
                .hasMessage("커플 플랜을 찾을 수 없습니다.");
    }

    @Test
    void share는_구독이_만료된_커플_플랜이면_403을_던진다() {
        when(plans.findByIdAndUserId("plan-1", "user-1")).thenReturn(Optional.of(personalPlan()));
        when(members.findByUserId("user-1")).thenReturn(Optional.of(membership()));
        when(subscriptionAccess.hasAccess("user-1")).thenReturn(false);

        assertThatThrownBy(() -> service.share("user-1", "plan-1", "2026-04-16T00:00:00.000Z"))
                .satisfies(t -> assertStatus(t, HttpStatus.FORBIDDEN))
                .hasMessage("커플 플랜 구독이 만료되어 읽기 전용입니다.");
    }

    @Test
    void share는_stale_updatedAt이면_409를_던진다() {
        when(plans.findByIdAndUserId("plan-1", "user-1")).thenReturn(Optional.of(personalPlan()));
        when(members.findByUserId("user-1")).thenReturn(Optional.of(membership()));
        when(subscriptionAccess.hasAccess("user-1")).thenReturn(true);
        when(plans.shareIfUnchanged(any(), any(), any(), any(), any())).thenReturn(0);

        assertThatThrownBy(() -> service.share("user-1", "plan-1", "2026-04-15T00:00:00.000Z"))
                .isInstanceOf(PlanConflictException.class);
    }

    @Test
    void createMemo는_개인_일정이면_400을_던진다() {
        when(plans.findAccessibleById("plan-1", "user-1")).thenReturn(Optional.of(personalPlan()));

        assertThatThrownBy(() -> service.createMemo("user-1", "plan-1", new CreatePlanMemoRequest("메모")))
                .satisfies(t -> assertStatus(t, HttpStatus.BAD_REQUEST))
                .hasMessage("공유 일정에만 메모를 작성할 수 있습니다.");
    }

    @Test
    void listMemos는_개인_일정이면_400을_던진다() {
        when(plans.findAccessibleById("plan-1", "user-1")).thenReturn(Optional.of(personalPlan()));

        assertThatThrownBy(() -> service.listMemos("user-1", "plan-1"))
                .satisfies(t -> assertStatus(t, HttpStatus.BAD_REQUEST))
                .hasMessage("공유 일정의 메모만 확인할 수 있습니다.");
    }

    @Test
    void generate는_같은_입력_최근_10개_장소_이력을_AI_파이프라인에_전달한다() {
        Plan same = new Plan();
        same.setId("p-a");
        same.setRawInput("홍대 맛집");
        Plan other = new Plan();
        other.setId("p-b");
        other.setRawInput("다른 입력");
        when(plans.findTop50ByUserIdAndModeOrderByCreatedAtDesc("user-1", "date")).thenReturn(List.of(same, other));
        when(planItems.findByPlanIdInOrderByOrderAsc(anyList())).thenAnswer(inv -> {
            List<String> ids = inv.getArgument(0);
            assertThat(ids).containsExactly("p-a");
            return List.of(item("p-a", "A식당"), item("p-a", "스타벅스 홍대점"));
        });
        PipelineResult result = new PipelineResult("홍대 데이트", List.of(), List.of(), 0, List.of(), 0);
        when(aiService.runPipeline(any(), any(), nullable(DiversityHistory.class))).thenReturn(result);
        when(plans.saveAndFlush(any(Plan.class))).thenAnswer(inv -> {
            Plan saved = inv.getArgument(0);
            saved.setId("plan-1");
            return saved;
        });

        var response = service.generate("user-1", new GeneratePlanRequest("홍대   맛집", "date", null));

        ArgumentCaptor<DiversityHistory> history = ArgumentCaptor.forClass(DiversityHistory.class);
        verify(aiService).runPipeline(eq("홍대   맛집"), eq("date"), history.capture());
        assertThat(history.getValue().placeCounts).containsOnly(Map.entry("a식당", 1), Map.entry("스타벅스홍대점", 1));
        assertThat(history.getValue().chainCounts).containsOnly(Map.entry("스타벅스", 1));
        verify(apiBudgetTracker).trackRequest("user-1", "unknown", "unknown", 0.0);
        assertThat(response.planId()).isEqualTo("plan-1");
        assertThat(response.workspace()).isNull();
    }

    private static PlanItem item(String planId, String name) {
        PlanItem i = new PlanItem();
        i.setPlanId(planId);
        i.setName(name);
        return i;
    }
}
