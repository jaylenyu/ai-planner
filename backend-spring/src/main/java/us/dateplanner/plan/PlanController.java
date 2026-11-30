package us.dateplanner.plan;

import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import us.dateplanner.plan.dto.CreatePlanItemRequest;
import us.dateplanner.plan.dto.CreatePlanMemoRequest;
import us.dateplanner.plan.dto.GeneratePlanRequest;
import us.dateplanner.plan.dto.GeneratedPlanResponse;
import us.dateplanner.plan.dto.PlanResponse;
import us.dateplanner.plan.dto.SavePlanDraftRequest;
import us.dateplanner.plan.dto.UpdatePlanItemRequest;
import us.dateplanner.plan.dto.UpdatePlanRequest;
import us.dateplanner.plan.dto.UpdatedAtRequest;
import us.dateplanner.security.AuthenticatedUser;

/** POST routes answer 201 like Nest's default; PATCH/DELETE/GET answer 200. */
@RestController
@RequestMapping("/plan")
public class PlanController {

    private final PlanService planService;

    public PlanController(PlanService planService) {
        this.planService = planService;
    }

    @GetMapping("/list")
    public List<PlanResponse.ListRow> list(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) String categoryId,
            @RequestParam(required = false) String scope) {
        return planService.list(user.userId(), categoryId, scope);
    }

    @GetMapping("/{id}")
    public PlanResponse get(@PathVariable String id, @AuthenticationPrincipal AuthenticatedUser user) {
        return planService.get(user.userId(), id);
    }

    @PatchMapping("/{id}")
    public PlanResponse update(
            @PathVariable String id,
            @Valid @RequestBody UpdatePlanRequest dto,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return planService.update(user.userId(), id, dto);
    }

    @PostMapping("/{id}/share")
    @ResponseStatus(HttpStatus.CREATED)
    public PlanResponse share(
            @PathVariable String id,
            @Valid @RequestBody UpdatedAtRequest dto,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return planService.share(user.userId(), id, dto.updatedAt());
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable String id, @AuthenticationPrincipal AuthenticatedUser user) {
        return planService.delete(user.userId(), id);
    }

    @PostMapping("/{id}/items")
    @ResponseStatus(HttpStatus.CREATED)
    public PlanResponse addItem(
            @PathVariable String id,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody CreatePlanItemRequest dto) {
        return planService.addItem(user.userId(), id, dto);
    }

    @PatchMapping("/{id}/items/{itemId}")
    public PlanResponse updateItem(
            @PathVariable String id,
            @PathVariable String itemId,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody UpdatePlanItemRequest dto) {
        return planService.updateItem(user.userId(), id, itemId, dto);
    }

    /** The client sends {updatedAt} as the DELETE body. */
    @DeleteMapping("/{id}/items/{itemId}")
    public PlanResponse deleteItem(
            @PathVariable String id,
            @PathVariable String itemId,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody UpdatedAtRequest dto) {
        return planService.deleteItem(user.userId(), id, itemId, dto.updatedAt());
    }

    @GetMapping("/{id}/memos")
    public List<PlanResponse.Memo> listMemos(@PathVariable String id, @AuthenticationPrincipal AuthenticatedUser user) {
        return planService.listMemos(user.userId(), id);
    }

    @PostMapping("/{id}/memos")
    @ResponseStatus(HttpStatus.CREATED)
    public PlanResponse.Memo createMemo(
            @PathVariable String id,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody CreatePlanMemoRequest dto) {
        return planService.createMemo(user.userId(), id, dto);
    }

    @DeleteMapping("/{id}/memos/{memoId}")
    public Map<String, Object> deleteMemo(
            @PathVariable String id, @PathVariable String memoId, @AuthenticationPrincipal AuthenticatedUser user) {
        return planService.deleteMemo(user.userId(), id, memoId);
    }

    @PostMapping("/generate")
    @ResponseStatus(HttpStatus.CREATED)
    public GeneratedPlanResponse generate(
            @Valid @RequestBody GeneratePlanRequest dto, @AuthenticationPrincipal AuthenticatedUser user) {
        return planService.generate(user.userId(), dto);
    }

    @PostMapping("/preview")
    @ResponseStatus(HttpStatus.CREATED)
    public GeneratedPlanResponse preview(
            @Valid @RequestBody GeneratePlanRequest dto, @AuthenticationPrincipal AuthenticatedUser user) {
        return planService.preview(user.userId(), dto);
    }

    @PostMapping("/save")
    @ResponseStatus(HttpStatus.CREATED)
    public GeneratedPlanResponse saveDraft(
            @Valid @RequestBody SavePlanDraftRequest dto, @AuthenticationPrincipal AuthenticatedUser user) {
        return planService.saveDraft(user.userId(), dto);
    }
}
