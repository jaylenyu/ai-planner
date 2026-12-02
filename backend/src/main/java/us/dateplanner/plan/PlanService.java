package us.dateplanner.plan;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import us.dateplanner.ai.AiService;
import us.dateplanner.ai.model.DiversityHistory;
import us.dateplanner.ai.model.PipelineResult;
import us.dateplanner.ai.model.ScheduleItem;
import us.dateplanner.ai.util.PlaceDiversityUtil;
import us.dateplanner.category.dto.CategoryResponse;
import us.dateplanner.common.ApiException;
import us.dateplanner.common.SubscriptionAccess;
import us.dateplanner.common.UserSummary;
import us.dateplanner.entity.Plan;
import us.dateplanner.entity.PlanItem;
import us.dateplanner.entity.PlanMemo;
import us.dateplanner.entity.WorkspaceMember;
import us.dateplanner.notification.NotificationService;
import us.dateplanner.plan.dto.CreatePlanItemRequest;
import us.dateplanner.plan.dto.CreatePlanMemoRequest;
import us.dateplanner.plan.dto.GeneratePlanRequest;
import us.dateplanner.plan.dto.GeneratedPlanResponse;
import us.dateplanner.plan.dto.PlanResponse;
import us.dateplanner.plan.dto.SavePlanDraftRequest;
import us.dateplanner.plan.dto.UpdatePlanItemRequest;
import us.dateplanner.plan.dto.UpdatePlanRequest;
import us.dateplanner.repository.CategoryRepository;
import us.dateplanner.repository.PlanItemRepository;
import us.dateplanner.repository.PlanMemoRepository;
import us.dateplanner.repository.PlanRepository;
import us.dateplanner.repository.UserRepository;
import us.dateplanner.repository.WorkspaceMemberRepository;

@Service
public class PlanService {

    private static final Logger log = LoggerFactory.getLogger(PlanService.class);
    private static final long PLAN_DRAFT_TTL_MS = 20 * 60 * 1000L;
    private static final String NO_WORKSPACE = "커플 플랜을 찾을 수 없습니다.";
    private static final String PLAN_NOT_FOUND = "플랜을 찾을 수 없습니다.";

    private record PlanDraft(String userId, String rawInput, String mode, long expiresAt, PipelineResult result) {}

    private final Map<String, PlanDraft> drafts = new ConcurrentHashMap<>();

    private final PlanRepository plans;
    private final PlanItemRepository planItems;
    private final PlanMemoRepository planMemos;
    private final CategoryRepository categories;
    private final WorkspaceMemberRepository members;
    private final UserRepository users;
    private final AiService aiService;
    private final SubscriptionAccess subscriptionAccess;
    private final NotificationService notificationService;
    private final ApiBudgetTracker apiBudgetTracker;
    private final TransactionTemplate tx;

    public PlanService(
            PlanRepository plans,
            PlanItemRepository planItems,
            PlanMemoRepository planMemos,
            CategoryRepository categories,
            WorkspaceMemberRepository members,
            UserRepository users,
            AiService aiService,
            SubscriptionAccess subscriptionAccess,
            NotificationService notificationService,
            ApiBudgetTracker apiBudgetTracker,
            TransactionTemplate tx) {
        this.plans = plans;
        this.planItems = planItems;
        this.planMemos = planMemos;
        this.categories = categories;
        this.members = members;
        this.users = users;
        this.aiService = aiService;
        this.subscriptionAccess = subscriptionAccess;
        this.notificationService = notificationService;
        this.apiBudgetTracker = apiBudgetTracker;
        this.tx = tx;
    }

    // ---------------------------------------------------------------- helpers

    private WorkspaceMember assertWorkspaceWritable(String userId, String workspaceId) {
        WorkspaceMember membership = members.findByUserIdAndWorkspaceId(userId, workspaceId)
                .orElseThrow(() -> ApiException.notFound(NO_WORKSPACE));
        assertOwnerHasAccess(membership);
        return membership;
    }

    private WorkspaceMember getCurrentWorkspaceMembership(String userId) {
        WorkspaceMember membership = members.findByUserId(userId)
                .orElseThrow(() -> ApiException.notFound(NO_WORKSPACE));
        assertOwnerHasAccess(membership);
        return membership;
    }

    private void assertOwnerHasAccess(WorkspaceMember membership) {
        if (!subscriptionAccess.hasAccess(membership.getWorkspace().getOwnerId())) {
            throw ApiException.forbidden("커플 플랜 구독이 만료되어 읽기 전용입니다.");
        }
    }

    private void notifyWorkspaceMembers(String workspaceId, String actorUserId, String type, Map<String, Object> payload) {
        if (workspaceId == null) return;
        List<String> userIds = members.findByWorkspaceIdAndUserIdNot(workspaceId, actorUserId).stream()
                .map(WorkspaceMember::getUserId)
                .toList();
        notificationService.createMany(userIds, type, payload);
    }

    private static Map<String, Object> payload(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    private static String workspaceName(PlanResponse plan) {
        return plan.workspace() == null ? null : plan.workspace().name();
    }

    private static String normalizeRawInput(String rawInput) {
        return rawInput.replaceAll("\\s+", " ").trim().toLowerCase();
    }

    private static Instant parseInstant(String value) {
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            try {
                return OffsetDateTime.parse(value).toInstant();
            } catch (DateTimeParseException e2) {
                throw ApiException.badRequest("updatedAt 형식이 올바르지 않습니다.");
            }
        }
    }

    private DiversityHistory buildDiversityHistory(String userId, String rawInput, String mode) {
        String target = normalizeRawInput(rawInput);
        List<Plan> matched = plans.findTop50ByUserIdAndModeOrderByCreatedAtDesc(userId, mode).stream()
                .filter(p -> normalizeRawInput(p.getRawInput()).equals(target))
                .limit(10)
                .toList();
        DiversityHistory history = DiversityHistory.empty();
        if (matched.isEmpty()) return history;

        Map<String, List<PlanItem>> itemsByPlan = planItems
                .findByPlanIdInOrderByOrderAsc(matched.stream().map(Plan::getId).toList()).stream()
                .collect(Collectors.groupingBy(PlanItem::getPlanId));
        for (Plan plan : matched) {
            for (PlanItem item : itemsByPlan.getOrDefault(plan.getId(), List.of())) {
                String placeKey = PlaceDiversityUtil.normalizePlaceKey(item.getName());
                if (placeKey == null || placeKey.isEmpty()) continue;
                history.placeCounts.merge(placeKey, 1, Integer::sum);
                String chainBrand = PlaceDiversityUtil.getChainBrand(item.getName());
                if (chainBrand != null) history.chainCounts.merge(chainBrand, 1, Integer::sum);
            }
        }
        return history;
    }

    /** Builds the responses of the original `planInclude` with a constant number of queries. */
    private PlanResponse toResponse(Plan p) {
        List<PlanResponse.Item> items = planItems.findByPlanIdOrderByOrderAsc(p.getId()).stream()
                .map(PlanResponse.Item::of)
                .toList();
        List<PlanResponse.Memo> memos = planMemos.findByPlanIdOrderByCreatedAtAsc(p.getId()).stream()
                .map(m -> PlanResponse.Memo.of(m, UserSummary.of(m.getAuthor())))
                .toList();
        PlanResponse.Workspace workspace = p.getWorkspace() == null
                ? null
                : new PlanResponse.Workspace(p.getWorkspace().getId(), p.getWorkspace().getName(), p.getWorkspace().getOwnerId());
        return new PlanResponse(p.getId(), p.getUserId(), p.getWorkspaceId(), p.getCategoryId(), p.getRawInput(), p.getMode(),
                p.getSummary(), p.getUpdatedAt(), p.getCreatedAt(), CategoryResponse.of(p.getCategory()), workspace,
                UserSummary.of(p.getUser()), items, memos);
    }

    private PlanResponse touchPlan(String userId, String planId, String updatedAt) {
        PlanResponse current = get(userId, planId);
        if (plans.touchIfUnchanged(planId, parseInstant(updatedAt), Instant.now()) == 0) {
            throw new PlanConflictException(current);
        }
        return current;
    }

    // ------------------------------------------------------------------- CRUD

    public List<PlanResponse.ListRow> list(String userId, String categoryId, String scope) {
        if (categoryId != null && categoryId.isEmpty()) categoryId = null; // Nest: `categoryId ? {categoryId} : {}`
        List<Plan> found = "shared".equals(scope)
                ? plans.listShared(userId, categoryId)
                : "personal".equals(scope) ? plans.listPersonal(userId, categoryId) : plans.listAll(userId, categoryId);
        if (found.isEmpty()) return List.of();

        Map<String, List<PlanResponse.Item>> itemsByPlan = planItems
                .findByPlanIdInOrderByOrderAsc(found.stream().map(Plan::getId).toList()).stream()
                .collect(Collectors.groupingBy(PlanItem::getPlanId, Collectors.mapping(PlanResponse.Item::of, Collectors.toList())));
        return found.stream()
                .map(p -> new PlanResponse.ListRow(p.getId(), p.getUserId(), p.getWorkspaceId(), p.getCategoryId(),
                        p.getRawInput(), p.getMode(), p.getSummary(), p.getUpdatedAt(), p.getCreatedAt(),
                        CategoryResponse.of(p.getCategory()),
                        p.getWorkspace() == null ? null : new PlanResponse.WorkspaceBrief(p.getWorkspace().getId(), p.getWorkspace().getName()),
                        UserSummary.of(p.getUser()), itemsByPlan.getOrDefault(p.getId(), List.of())))
                .toList();
    }

    public PlanResponse get(String userId, String planId) {
        Plan plan = plans.findAccessibleById(planId, userId).orElseThrow(() -> ApiException.notFound(PLAN_NOT_FOUND));
        return toResponse(plan);
    }

    public PlanResponse update(String userId, String planId, UpdatePlanRequest dto) {
        PlanResponse current = get(userId, planId);
        if (current.workspaceId() != null) assertWorkspaceWritable(userId, current.workspaceId());
        String nextCategoryId = dto.isCategoryIdPresent() ? dto.getCategoryId() : current.categoryId();

        if (nextCategoryId != null && !nextCategoryId.isEmpty()
                && categories.findByIdAndUserId(nextCategoryId, userId).isEmpty()) {
            throw ApiException.notFound("카테고리를 찾을 수 없습니다.");
        }

        String summary = dto.isSummaryPresent() ? dto.getSummary() : current.summary();
        if (plans.updateIfUnchanged(planId, parseInstant(dto.getUpdatedAt()), summary, nextCategoryId, Instant.now()) == 0) {
            throw new PlanConflictException(current);
        }

        PlanResponse updated = get(userId, planId);
        notifyWorkspaceMembers(updated.workspaceId(), userId, "plan_edited",
                payload("planId", updated.id(), "summary", updated.summary(), "workspaceName", workspaceName(updated)));
        return updated;
    }

    public PlanResponse share(String userId, String planId, String updatedAt) {
        Plan found = plans.findByIdAndUserId(planId, userId).orElseThrow(() -> ApiException.notFound(PLAN_NOT_FOUND));
        if (found.getWorkspaceId() != null) {
            throw ApiException.badRequest("이미 커플 플랜에 공유된 일정입니다.");
        }
        PlanResponse current = toResponse(found);

        WorkspaceMember membership = getCurrentWorkspaceMembership(userId);
        if (plans.shareIfUnchanged(planId, userId, parseInstant(updatedAt), membership.getWorkspaceId(), Instant.now()) == 0) {
            throw new PlanConflictException(current);
        }

        PlanResponse updated = get(userId, planId);
        notifyWorkspaceMembers(membership.getWorkspaceId(), userId, "plan_shared",
                payload("planId", updated.id(), "summary", updated.summary(), "workspaceName", membership.getWorkspace().getName()));
        return updated;
    }

    public Map<String, Object> delete(String userId, String planId) {
        PlanResponse current = get(userId, planId);
        if (current.workspaceId() != null) assertWorkspaceWritable(userId, current.workspaceId());
        plans.deletePlanById(planId);

        notifyWorkspaceMembers(current.workspaceId(), userId, "plan_deleted",
                payload("planId", planId, "summary", current.summary(), "workspaceName", workspaceName(current)));
        return Map.of("deleted", true);
    }

    // ----------------------------------------------------------- generation

    private void pruneExpiredDrafts() {
        long now = System.currentTimeMillis();
        for (Iterator<PlanDraft> it = drafts.values().iterator(); it.hasNext(); ) {
            if (it.next().expiresAt() <= now) it.remove();
        }
    }

    private void track(String userId, PipelineResult result) {
        try {
            apiBudgetTracker.trackRequest(userId, "unknown", "unknown", result.llmCost());
        } catch (RuntimeException e) {
            log.warn("API budget tracking failed: {}", e.getMessage());
        }
    }

    private GeneratedPlanResponse createPlanFromResult(
            String userId, String rawInput, String mode, String workspaceId, PipelineResult result) {
        Plan plan = tx.execute(status -> {
            Plan p = new Plan();
            p.setUserId(userId);
            p.setWorkspaceId(workspaceId);
            p.setRawInput(rawInput);
            p.setMode(mode);
            p.setSummary(result.summary());
            Plan saved = plans.saveAndFlush(p);

            List<PlanItem> items = new ArrayList<>();
            for (ScheduleItem s : result.items()) {
                PlanItem item = new PlanItem();
                item.setPlanId(saved.getId());
                item.setOrder(s.order);
                item.setName(s.name);
                item.setLat(s.lat);
                item.setLng(s.lng);
                item.setType(s.type);
                item.setTime(s.time);
                item.setAddress(s.address == null ? "" : s.address);
                item.setLink(s.link);
                item.setSource(s.source);
                item.setDistanceFromPrev(s.distanceFromPrev);
                items.add(item);
            }
            planItems.saveAll(items);
            return saved;
        });

        log.info("플랜 저장 완료: {}", plan.getId());

        PlanResponse.WorkspaceBrief workspace = null;
        if (workspaceId != null) {
            WorkspaceMember membership = members.findByUserIdAndWorkspaceId(userId, workspaceId).orElse(null);
            if (membership != null) {
                workspace = new PlanResponse.WorkspaceBrief(workspaceId, membership.getWorkspace().getName());
            }
        }
        notifyWorkspaceMembers(workspaceId, userId, "plan_created",
                payload("planId", plan.getId(), "summary", result.summary(), "workspaceName", workspace == null ? null : workspace.name()));

        return new GeneratedPlanResponse(plan.getId(), null, result.summary(), result.items(), result.polyline(),
                result.totalDurationMin(), result.unsupportedHints(), workspace);
    }

    public GeneratedPlanResponse preview(String userId, GeneratePlanRequest dto) {
        DiversityHistory history = buildDiversityHistory(userId, dto.rawInput(), dto.mode());
        PipelineResult result = aiService.runPipeline(dto.rawInput(), dto.mode(), history);
        track(userId, result);

        pruneExpiredDrafts();
        String draftId = UUID.randomUUID().toString();
        drafts.put(draftId, new PlanDraft(userId, dto.rawInput(), dto.mode(), System.currentTimeMillis() + PLAN_DRAFT_TTL_MS, result));

        return new GeneratedPlanResponse(null, draftId, result.summary(), result.items(), result.polyline(),
                result.totalDurationMin(), result.unsupportedHints(), null);
    }

    public GeneratedPlanResponse saveDraft(String userId, SavePlanDraftRequest dto) {
        pruneExpiredDrafts();
        PlanDraft draft = drafts.get(dto.draftId());
        if (draft == null || !draft.userId().equals(userId)) {
            throw ApiException.notFound("저장할 일정을 찾을 수 없습니다.");
        }

        String workspaceId = null;
        if ("shared".equals(dto.scope())) {
            WorkspaceMember membership = dto.workspaceId() != null && !dto.workspaceId().isEmpty()
                    ? assertWorkspaceWritable(userId, dto.workspaceId())
                    : getCurrentWorkspaceMembership(userId);
            workspaceId = membership.getWorkspaceId();
        }

        GeneratedPlanResponse saved = createPlanFromResult(userId, draft.rawInput(), draft.mode(), workspaceId, draft.result());
        drafts.remove(dto.draftId());
        return saved;
    }

    public GeneratedPlanResponse generate(String userId, GeneratePlanRequest dto) {
        String workspaceId = null;
        if (dto.workspaceId() != null && !dto.workspaceId().isEmpty()) {
            workspaceId = assertWorkspaceWritable(userId, dto.workspaceId()).getWorkspaceId();
        }

        DiversityHistory history = buildDiversityHistory(userId, dto.rawInput(), dto.mode());
        PipelineResult result = aiService.runPipeline(dto.rawInput(), dto.mode(), history);
        track(userId, result);

        return createPlanFromResult(userId, dto.rawInput(), dto.mode(), workspaceId, result);
    }

    // ------------------------------------------------------------------ items

    public PlanResponse addItem(String userId, String planId, CreatePlanItemRequest dto) {
        PlanResponse current = touchPlan(userId, planId, dto.updatedAt());
        if (current.workspaceId() != null) assertWorkspaceWritable(userId, current.workspaceId());
        int nextOrder = current.items().size() + 1;

        PlanItem item = new PlanItem();
        item.setPlanId(planId);
        item.setOrder(nextOrder);
        item.setName(dto.name());
        item.setType(dto.type());
        item.setTime(dto.time());
        item.setAddress(dto.address());
        item.setLat(dto.lat());
        item.setLng(dto.lng());
        item.setLink(dto.link());
        item.setSource(dto.source());
        item.setDistanceFromPrev(dto.distanceFromPrev());
        planItems.save(item);

        PlanResponse updated = get(userId, planId);
        notifyWorkspaceMembers(updated.workspaceId(), userId, "plan_item_added",
                payload("planId", updated.id(), "itemName", dto.name(), "workspaceName", workspaceName(updated)));
        return updated;
    }

    public PlanResponse updateItem(String userId, String planId, String itemId, UpdatePlanItemRequest dto) {
        PlanResponse current = touchPlan(userId, planId, dto.getUpdatedAt());
        if (current.workspaceId() != null) assertWorkspaceWritable(userId, current.workspaceId());
        PlanResponse.Item existing = findItem(current, itemId);

        PlanItem item = planItems.findById(itemId).orElseThrow(() -> ApiException.notFound("플랜 아이템을 찾을 수 없습니다."));
        item.setName(dto.getName() != null ? dto.getName() : existing.name());
        item.setType(dto.getType() != null ? dto.getType() : existing.type());
        item.setTime(dto.getTime() != null ? dto.getTime() : existing.time());
        item.setAddress(dto.getAddress() != null ? dto.getAddress() : existing.address());
        item.setLat(dto.getLat() != null ? dto.getLat() : existing.lat());
        item.setLng(dto.getLng() != null ? dto.getLng() : existing.lng());
        item.setLink(dto.isLinkPresent() ? dto.getLink() : existing.link());
        item.setSource(dto.isSourcePresent() ? dto.getSource() : existing.source());
        item.setDistanceFromPrev(dto.isDistanceFromPrevPresent() ? dto.getDistanceFromPrev() : existing.distanceFromPrev());
        planItems.save(item);

        PlanResponse updated = get(userId, planId);
        notifyWorkspaceMembers(updated.workspaceId(), userId, "plan_item_updated",
                payload("planId", updated.id(), "itemName", dto.getName() != null ? dto.getName() : existing.name(),
                        "workspaceName", workspaceName(updated)));
        return updated;
    }

    public PlanResponse deleteItem(String userId, String planId, String itemId, String updatedAt) {
        PlanResponse current = touchPlan(userId, planId, updatedAt);
        if (current.workspaceId() != null) assertWorkspaceWritable(userId, current.workspaceId());
        PlanResponse.Item existing = findItem(current, itemId);

        tx.executeWithoutResult(status -> {
            planItems.deleteItemById(itemId);
            planItems.renumberExcluding(planId, itemId);
        });

        PlanResponse updated = get(userId, planId);
        notifyWorkspaceMembers(updated.workspaceId(), userId, "plan_item_deleted",
                payload("planId", updated.id(), "itemName", existing.name(), "workspaceName", workspaceName(updated)));
        return updated;
    }

    private static PlanResponse.Item findItem(PlanResponse plan, String itemId) {
        return plan.items().stream()
                .filter(i -> i.id().equals(itemId))
                .findFirst()
                .orElseThrow(() -> ApiException.notFound("플랜 아이템을 찾을 수 없습니다."));
    }

    // ------------------------------------------------------------------ memos

    public List<PlanResponse.Memo> listMemos(String userId, String planId) {
        PlanResponse plan = get(userId, planId);
        if (plan.workspaceId() == null) {
            throw ApiException.badRequest("공유 일정의 메모만 확인할 수 있습니다.");
        }
        return plan.memos();
    }

    public PlanResponse.Memo createMemo(String userId, String planId, CreatePlanMemoRequest dto) {
        PlanResponse plan = get(userId, planId);
        if (plan.workspaceId() == null) {
            throw ApiException.badRequest("공유 일정에만 메모를 작성할 수 있습니다.");
        }
        assertWorkspaceWritable(userId, plan.workspaceId());

        PlanMemo memo = new PlanMemo();
        memo.setPlanId(planId);
        memo.setAuthorId(userId);
        memo.setContent(dto.content().trim());
        PlanMemo saved = planMemos.saveAndFlush(memo);
        UserSummary author = users.findById(userId).map(UserSummary::of).orElse(null);

        notifyWorkspaceMembers(plan.workspaceId(), userId, "memo_added",
                payload("planId", plan.id(), "summary", plan.summary(), "workspaceName", workspaceName(plan)));
        return PlanResponse.Memo.of(saved, author);
    }

    public Map<String, Object> deleteMemo(String userId, String planId, String memoId) {
        PlanResponse plan = get(userId, planId);
        if (plan.workspaceId() == null) {
            throw ApiException.badRequest("공유 일정의 메모만 삭제할 수 있습니다.");
        }
        assertWorkspaceWritable(userId, plan.workspaceId());
        if (planMemos.deleteOwned(memoId, userId, planId) == 0) {
            throw ApiException.notFound("메모를 찾을 수 없습니다.");
        }
        return Map.of("deleted", true);
    }
}
