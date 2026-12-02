package us.dateplanner.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import us.dateplanner.ai.model.ScheduleItem;
import us.dateplanner.category.CategoryController;
import us.dateplanner.category.CategoryService;
import us.dateplanner.category.dto.CategoryResponse;
import us.dateplanner.common.ApiException;
import us.dateplanner.common.GlobalExceptionHandler;
import us.dateplanner.common.UserSummary;
import us.dateplanner.config.AppProperties;
import us.dateplanner.config.WebConfig;
import us.dateplanner.entity.Role;
import us.dateplanner.entity.User;
import us.dateplanner.notification.NotificationController;
import us.dateplanner.notification.NotificationResponse;
import us.dateplanner.notification.NotificationService;
import us.dateplanner.plan.PlanConflictException;
import us.dateplanner.plan.PlanController;
import us.dateplanner.plan.PlanExceptionHandler;
import us.dateplanner.plan.PlanService;
import us.dateplanner.plan.dto.GeneratedPlanResponse;
import us.dateplanner.plan.dto.PlanResponse;
import us.dateplanner.plan.dto.UpdatePlanItemRequest;
import us.dateplanner.plan.dto.UpdatePlanRequest;
import us.dateplanner.repository.UserRepository;
import us.dateplanner.security.JwtService;
import us.dateplanner.security.SecurityConfig;
import us.dateplanner.workspace.WorkspaceController;
import us.dateplanner.workspace.WorkspaceService;
import us.dateplanner.workspace.dto.WorkspaceResponse;

/** HTTP contract of plan / category / notification / workspace: paths, methods, status codes, keys, messages. */
@WebMvcTest(controllers = {PlanController.class, CategoryController.class, NotificationController.class, WorkspaceController.class})
@Import({SecurityConfig.class, WebConfig.class, GlobalExceptionHandler.class, PlanExceptionHandler.class, JwtService.class})
@EnableConfigurationProperties(AppProperties.class)
@TestPropertySource(properties = {
    "app.jwt.secret=test-secret-test-secret-test-secret-123456",
    "app.jwt.expires-in=15m",
    "app.cors-origin=http://localhost:3000",
    "spring.jackson.deserialization.fail-on-unknown-properties=true",
})
class DomainContractTest {

    static final String UPDATED_AT = "2026-04-16T00:00:00.000Z";

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockitoBean UserRepository users;
    @MockitoBean JdbcTemplate jdbc;
    @MockitoBean PlanService planService;
    @MockitoBean CategoryService categoryService;
    @MockitoBean NotificationService notificationService;
    @MockitoBean WorkspaceService workspaceService;

    @BeforeEach
    void stubUser() {
        User u = new User();
        u.setId("u1");
        u.setEmail("a@b.c");
        u.setNickname("nick");
        u.setRole(Role.USER);
        u.setIsSuspended(false);
        when(users.findById("u1")).thenReturn(Optional.of(u));
    }

    private String bearer() {
        return "Bearer " + jwt.issueAccessToken(Map.of("email", "a@b.c", "role", "USER"), "u1");
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder b) {
        return b.header("Authorization", bearer()).contentType(MediaType.APPLICATION_JSON);
    }

    private static PlanResponse samplePlan() {
        return new PlanResponse("plan-1", "u1", "ws-1", null, "홍대 맛집", "date", "요약",
                Instant.parse(UPDATED_AT), Instant.parse("2026-04-15T00:00:00Z"), null,
                new PlanResponse.Workspace("ws-1", "우리 일정", "u1"),
                new UserSummary("u1", "a@b.c", "nick"),
                List.of(new PlanResponse.Item("i1", "plan-1", 1, "식당", 37.5, 127.0, "restaurant", "18:00", "서울", null, "naver", null)),
                List.of(new PlanResponse.Memo("m1", "plan-1", "u1", "메모", Instant.parse("2026-04-15T01:00:00Z"),
                        new UserSummary("u1", "a@b.c", "nick"))));
    }

    // ------------------------------------------------------------------ auth

    @Test
    void 모든_도메인_라우트는_토큰이_없으면_401() throws Exception {
        for (String path : List.of("/api/plan/list", "/api/plan/p1", "/api/category/list", "/api/notification/unread", "/api/workspace/mine")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.statusCode").value(401));
        }
    }

    // ------------------------------------------------------------------ plan

    @Test
    void plan_list는_list_라우트로_매핑되고_쿼리를_전달한다() throws Exception {
        PlanResponse.ListRow row = new PlanResponse.ListRow("plan-1", "u1", null, "c1", "raw", "date", "s",
                Instant.parse(UPDATED_AT), Instant.parse(UPDATED_AT), null, null, new UserSummary("u1", "a@b.c", "nick"), List.of());
        when(planService.list("u1", "c1", "shared")).thenReturn(List.of(row));

        mvc.perform(auth(get("/api/plan/list?categoryId=c1&scope=shared")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("plan-1"))
                .andExpect(jsonPath("$[0].workspace").value((Object) null))
                .andExpect(jsonPath("$[0].items").isArray())
                .andExpect(jsonPath("$[0].updatedAt").value(UPDATED_AT));
        verify(planService, never()).get(any(), any());
    }

    @Test
    void plan_get은_중첩_relation_shape를_돌려준다() throws Exception {
        when(planService.get("u1", "plan-1")).thenReturn(samplePlan());

        mvc.perform(auth(get("/api/plan/plan-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("plan-1"))
                .andExpect(jsonPath("$.workspace.ownerId").value("u1"))
                .andExpect(jsonPath("$.user.nickname").value("nick"))
                .andExpect(jsonPath("$.category").value((Object) null))
                .andExpect(jsonPath("$.items[0].order").value(1))
                .andExpect(jsonPath("$.items[0].distanceFromPrev").value((Object) null))
                .andExpect(jsonPath("$.memos[0].author.email").value("a@b.c"))
                .andExpect(jsonPath("$.memos[0].createdAt").value("2026-04-15T01:00:00.000Z"));
    }

    @Test
    void plan_get이_없으면_404_Nest_본문() throws Exception {
        when(planService.get("u1", "nope")).thenThrow(ApiException.notFound("플랜을 찾을 수 없습니다."));

        mvc.perform(auth(get("/api/plan/nope")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("플랜을 찾을 수 없습니다."))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.statusCode").value(404));
    }

    @Test
    void plan_update_충돌은_409_message와_currentPlan() throws Exception {
        when(planService.update(eq("u1"), eq("plan-1"), any())).thenThrow(new PlanConflictException(samplePlan()));

        mvc.perform(auth(patch("/api/plan/plan-1")).content("{\"updatedAt\":\"" + UPDATED_AT + "\",\"summary\":\"x\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("다른 기기에서 플랜이 수정되었습니다. 다시 불러와주세요."))
                .andExpect(jsonPath("$.currentPlan.id").value("plan-1"))
                .andExpect(jsonPath("$.statusCode").doesNotExist());
    }

    @Test
    void plan_update는_명시적_null과_생략을_구분한다() throws Exception {
        when(planService.update(eq("u1"), eq("plan-1"), any())).thenReturn(samplePlan());

        mvc.perform(auth(patch("/api/plan/plan-1")).content("{\"updatedAt\":\"" + UPDATED_AT + "\",\"summary\":null}"))
                .andExpect(status().isOk());

        ArgumentCaptor<UpdatePlanRequest> captor = ArgumentCaptor.forClass(UpdatePlanRequest.class);
        verify(planService).update(eq("u1"), eq("plan-1"), captor.capture());
        assertThat(captor.getValue().isSummaryPresent()).isTrue();
        assertThat(captor.getValue().getSummary()).isNull();
        assertThat(captor.getValue().isCategoryIdPresent()).isFalse();
    }

    @Test
    void plan_update_알_수_없는_필드는_400() throws Exception {
        mvc.perform(auth(patch("/api/plan/plan-1")).content("{\"updatedAt\":\"" + UPDATED_AT + "\",\"hacker\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("property hacker should not exist"));
    }

    @Test
    void plan_share는_201() throws Exception {
        when(planService.share("u1", "plan-1", UPDATED_AT)).thenReturn(samplePlan());

        mvc.perform(auth(post("/api/plan/plan-1/share")).content("{\"updatedAt\":\"" + UPDATED_AT + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("plan-1"));
    }

    @Test
    void plan_delete는_200_deleted() throws Exception {
        when(planService.delete("u1", "plan-1")).thenReturn(Map.of("deleted", true));

        mvc.perform(auth(delete("/api/plan/plan-1"))).andExpect(status().isOk()).andExpect(jsonPath("$.deleted").value(true));
    }

    @Test
    void plan_item_추가는_201이고_검증_메시지를_돌려준다() throws Exception {
        when(planService.addItem(eq("u1"), eq("plan-1"), any())).thenReturn(samplePlan());
        String ok = "{\"updatedAt\":\"" + UPDATED_AT + "\",\"name\":\"식당\",\"type\":\"restaurant\",\"time\":\"18:00\","
                + "\"address\":\"서울\",\"lat\":37.5,\"lng\":127.0,\"distanceFromPrev\":1.2}";
        mvc.perform(auth(post("/api/plan/plan-1/items")).content(ok)).andExpect(status().isCreated());

        String bad = "{\"updatedAt\":\"" + UPDATED_AT + "\",\"name\":\"" + "가".repeat(121) + "\",\"type\":\"t\",\"time\":\"t\","
                + "\"address\":\"a\",\"lat\":1,\"lng\":1,\"distanceFromPrev\":-1}";
        mvc.perform(auth(post("/api/plan/plan-1/items")).content(bad))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[?(@ == 'name must be shorter than or equal to 120 characters')]").exists())
                .andExpect(jsonPath("$.message[?(@ == 'distanceFromPrev must not be less than 0')]").exists())
                .andExpect(jsonPath("$.error").value("Bad Request"));
    }

    @Test
    void plan_item_수정은_200이고_null_link를_구분한다() throws Exception {
        when(planService.updateItem(eq("u1"), eq("plan-1"), eq("i1"), any())).thenReturn(samplePlan());

        mvc.perform(auth(patch("/api/plan/plan-1/items/i1")).content("{\"updatedAt\":\"" + UPDATED_AT + "\",\"link\":null}"))
                .andExpect(status().isOk());

        ArgumentCaptor<UpdatePlanItemRequest> captor = ArgumentCaptor.forClass(UpdatePlanItemRequest.class);
        verify(planService).updateItem(eq("u1"), eq("plan-1"), eq("i1"), captor.capture());
        assertThat(captor.getValue().isLinkPresent()).isTrue();
        assertThat(captor.getValue().isSourcePresent()).isFalse();
    }

    @Test
    void plan_item_삭제는_DELETE_body를_받는다() throws Exception {
        when(planService.deleteItem("u1", "plan-1", "i1", UPDATED_AT)).thenReturn(samplePlan());

        mvc.perform(auth(delete("/api/plan/plan-1/items/i1")).content("{\"updatedAt\":\"" + UPDATED_AT + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value("i1"));
        verify(planService).deleteItem("u1", "plan-1", "i1", UPDATED_AT);
    }

    @Test
    void plan_item_삭제에_body가_없으면_400() throws Exception {
        mvc.perform(auth(delete("/api/plan/plan-1/items/i1"))).andExpect(status().isBadRequest());
    }

    @Test
    void plan_memo_라우트들() throws Exception {
        PlanResponse.Memo memo = samplePlan().memos().get(0);
        when(planService.listMemos("u1", "plan-1")).thenReturn(List.of(memo));
        when(planService.createMemo(eq("u1"), eq("plan-1"), any())).thenReturn(memo);
        when(planService.deleteMemo("u1", "plan-1", "m1")).thenReturn(Map.of("deleted", true));

        mvc.perform(auth(get("/api/plan/plan-1/memos"))).andExpect(status().isOk()).andExpect(jsonPath("$[0].content").value("메모"));
        mvc.perform(auth(post("/api/plan/plan-1/memos")).content("{\"content\":\"메모\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.author.id").value("u1"));
        mvc.perform(auth(delete("/api/plan/plan-1/memos/m1"))).andExpect(status().isOk()).andExpect(jsonPath("$.deleted").value(true));
        mvc.perform(auth(post("/api/plan/plan-1/memos")).content("{\"content\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("content must be longer than or equal to 1 characters"));
    }

    @Test
    void plan_generate는_201과_원본_응답_키() throws Exception {
        ScheduleItem item = new ScheduleItem();
        item.order = 1;
        item.name = "피자집";
        item.type = "restaurant";
        item.time = "18:00";
        item.address = "서울";
        item.source = "naver";
        when(planService.generate(eq("u1"), any())).thenReturn(new GeneratedPlanResponse("plan-9", null, "요약", List.of(item),
                List.<double[]>of(new double[] {37.5, 127.0}), 90, List.of(), new PlanResponse.WorkspaceBrief("ws-1", "우리 일정")));

        mvc.perform(auth(post("/api/plan/generate")).content("{\"rawInput\":\"연남동에서 피자 먹고 싶어.\",\"mode\":\"date\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.planId").value("plan-9"))
                .andExpect(jsonPath("$.draftId").doesNotExist())
                .andExpect(jsonPath("$.summary").value("요약"))
                .andExpect(jsonPath("$.items[0].name").value("피자집"))
                .andExpect(jsonPath("$.polyline[0][0]").value(37.5))
                .andExpect(jsonPath("$.totalDurationMin").value(90))
                .andExpect(jsonPath("$.unsupportedHints").isArray())
                .andExpect(jsonPath("$.workspace.name").value("우리 일정"));
    }

    @Test
    void plan_generate_검증_메시지는_한글_보존() throws Exception {
        mvc.perform(auth(post("/api/plan/generate")).content("{\"rawInput\":\"짧\",\"mode\":\"date\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("입력이 너무 짧습니다. 좀 더 자세히 알려주세요."));
        mvc.perform(auth(post("/api/plan/generate")).content("{\"rawInput\":\"" + "가".repeat(501) + "\",\"mode\":\"date\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("입력이 너무 깁니다. 500자 이내로 작성해주세요."));
        mvc.perform(auth(post("/api/plan/generate")).content("{\"rawInput\":\"연남동에서 피자\",\"mode\":\"week\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("mode must be one of the following values: date, trip"));
        verify(planService, never()).generate(any(), any());
    }

    @Test
    void plan_preview와_save는_201() throws Exception {
        when(planService.preview(eq("u1"), any())).thenReturn(
                new GeneratedPlanResponse(null, "draft-1", "요약", List.of(), List.of(), 0, List.of(), null));
        when(planService.saveDraft(eq("u1"), any())).thenReturn(
                new GeneratedPlanResponse("plan-2", null, "요약", List.of(), List.of(), 0, List.of(), null));

        mvc.perform(auth(post("/api/plan/preview")).content("{\"rawInput\":\"연남동에서 피자\",\"mode\":\"trip\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.draftId").value("draft-1"))
                .andExpect(jsonPath("$.planId").doesNotExist())
                .andExpect(jsonPath("$.workspace").value((Object) null));
        mvc.perform(auth(post("/api/plan/save")).content("{\"draftId\":\"draft-1\",\"scope\":\"personal\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.planId").value("plan-2"));
        mvc.perform(auth(post("/api/plan/save")).content("{\"draftId\":\"draft-1\",\"scope\":\"everyone\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("scope must be one of the following values: personal, shared"));
    }

    // -------------------------------------------------------------- category

    @Test
    void category_라우트들() throws Exception {
        CategoryResponse c = new CategoryResponse("c1", "u1", "데이트", "#6366f1", Instant.parse(UPDATED_AT), Instant.parse(UPDATED_AT));
        when(categoryService.list("u1")).thenReturn(List.of(c));
        when(categoryService.create(eq("u1"), any())).thenReturn(c);
        when(categoryService.update(eq("u1"), eq("c1"), any())).thenReturn(c);
        when(categoryService.delete("u1", "c1")).thenReturn(Map.of("deleted", true));

        mvc.perform(auth(get("/api/category/list"))).andExpect(status().isOk()).andExpect(jsonPath("$[0].color").value("#6366f1"));
        mvc.perform(auth(post("/api/category")).content("{\"name\":\"데이트\"}")).andExpect(status().isCreated());
        mvc.perform(auth(patch("/api/category/c1")).content("{\"color\":\"#111111\"}")).andExpect(status().isOk());
        mvc.perform(auth(delete("/api/category/c1"))).andExpect(status().isOk()).andExpect(jsonPath("$.deleted").value(true));
    }

    @Test
    void category_중복은_409_메시지_검증은_400() throws Exception {
        when(categoryService.create(eq("u1"), any())).thenThrow(ApiException.conflict("이미 존재하는 카테고리 이름입니다."));

        mvc.perform(auth(post("/api/category")).content("{\"name\":\"데이트\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("이미 존재하는 카테고리 이름입니다."))
                .andExpect(jsonPath("$.error").value("Conflict"));
        mvc.perform(auth(post("/api/category")).content("{\"name\":\"" + "가".repeat(31) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("name must be shorter than or equal to 30 characters"));
        mvc.perform(auth(post("/api/category")).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("name must be a string"));
    }

    // ---------------------------------------------------------- notification

    @Test
    void notification_라우트들() throws Exception {
        when(notificationService.listUnread("u1")).thenReturn(List.of(
                new NotificationResponse("n1", "u1", "plan_shared", Map.of("planId", "p1"), false, Instant.parse(UPDATED_AT))));
        when(notificationService.markAllRead("u1")).thenReturn(Map.of("updated", true));
        when(notificationService.markRead("u1", "n1")).thenReturn(Map.of("updated", true));
        when(notificationService.markRead("u1", "nope")).thenThrow(ApiException.notFound("알림을 찾을 수 없습니다."));

        mvc.perform(auth(get("/api/notification/unread")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].payload.planId").value("p1"))
                .andExpect(jsonPath("$[0].read").value(false));
        mvc.perform(auth(patch("/api/notification/read-all"))).andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(true));
        mvc.perform(auth(patch("/api/notification/n1/read"))).andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(true));
        mvc.perform(auth(patch("/api/notification/nope/read")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("알림을 찾을 수 없습니다."));
    }

    // ------------------------------------------------------------- workspace

    @Test
    void workspace_mine은_없으면_workspace_null만_돌려준다() throws Exception {
        when(workspaceService.getMine("u1")).thenReturn(new WorkspaceResponse.Mine(null, null));

        mvc.perform(auth(get("/api/workspace/mine")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workspace").value((Object) null))
                .andExpect(jsonPath("$.role").doesNotExist());
    }

    @Test
    void workspace_생성_초대_참여_해체() throws Exception {
        WorkspaceResponse ws = new WorkspaceResponse("ws-1", "우리 일정", "u1", Instant.parse(UPDATED_AT), Instant.parse(UPDATED_AT),
                List.of(new WorkspaceResponse.Member("m1", "ws-1", "u1", "owner", Instant.parse(UPDATED_AT), new UserSummary("u1", "a@b.c", "nick"))),
                List.of());
        when(workspaceService.create(eq("u1"), any())).thenReturn(new WorkspaceResponse.Mine(ws, "owner"));
        when(workspaceService.invite(eq("u1"), eq("ws-1"), any())).thenReturn(new WorkspaceResponse.Invited(
                new WorkspaceResponse.Invite("inv1", "ws-1", "u1", "x@y.z", "tok", "pending", Instant.parse(UPDATED_AT), null, Instant.parse(UPDATED_AT)),
                "http://localhost:3000/workspace/join/tok"));
        when(workspaceService.join("u1", "tok")).thenReturn(new WorkspaceResponse.Mine(ws, "member"));
        when(workspaceService.dissolve("u1", "ws-1")).thenReturn(Map.of("deleted", true));

        // body-less POST is accepted
        mvc.perform(post("/api/workspace").header("Authorization", bearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("owner"))
                .andExpect(jsonPath("$.workspace.members[0].user.email").value("a@b.c"));
        mvc.perform(auth(post("/api/workspace")).content("{\"name\":\"우리\"}")).andExpect(status().isCreated());
        mvc.perform(auth(post("/api/workspace/ws-1/invite")).content("{\"email\":\"x@y.z\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.invite.token").value("tok"))
                .andExpect(jsonPath("$.inviteUrl").value("http://localhost:3000/workspace/join/tok"));
        mvc.perform(auth(post("/api/workspace/join/tok"))).andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("member"));
        mvc.perform(auth(delete("/api/workspace/ws-1"))).andExpect(status().isOk()).andExpect(jsonPath("$.deleted").value(true));
    }

    @Test
    void workspace_검증과_에러_문구() throws Exception {
        mvc.perform(auth(post("/api/workspace/ws-1/invite")).content("{\"email\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("email must be an email"));
        mvc.perform(auth(post("/api/workspace")).content("{\"name\":\"" + "가".repeat(41) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("name must be shorter than or equal to 40 characters"));

        when(workspaceService.create(eq("u1"), any())).thenThrow(ApiException.forbidden("커플 플랜 구독이 필요합니다."));
        mvc.perform(auth(post("/api/workspace")).content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("커플 플랜 구독이 필요합니다."))
                .andExpect(jsonPath("$.error").value("Forbidden"));
    }
}
