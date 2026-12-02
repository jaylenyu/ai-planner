package us.dateplanner.plan.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import us.dateplanner.category.dto.CategoryResponse;
import us.dateplanner.common.UserSummary;
import us.dateplanner.entity.PlanItem;
import us.dateplanner.entity.PlanMemo;

/**
 * Prisma `plan` with the relations of the original `planInclude`
 * (category, workspace{id,name,ownerId}, user{id,email,nickname}, items, memos+author).
 */
public record PlanResponse(
        String id,
        String userId,
        String workspaceId,
        String categoryId,
        String rawInput,
        String mode,
        String summary,
        Instant updatedAt,
        Instant createdAt,
        CategoryResponse category,
        Workspace workspace,
        UserSummary user,
        List<Item> items,
        List<Memo> memos) {

    public record Workspace(String id, String name, String ownerId) {}

    public record Item(
            String id,
            String planId,
            Integer order,
            String name,
            Double lat,
            Double lng,
            String type,
            String time,
            String address,
            String link,
            String source,
            Double distanceFromPrev) {

        public static Item of(PlanItem i) {
            return new Item(i.getId(), i.getPlanId(), i.getOrder(), i.getName(), i.getLat(), i.getLng(), i.getType(),
                    i.getTime(), i.getAddress(), i.getLink(), i.getSource(), i.getDistanceFromPrev());
        }
    }

    public record Memo(String id, String planId, String authorId, String content, Instant createdAt, UserSummary author) {

        public static Memo of(PlanMemo m, UserSummary author) {
            return new Memo(m.getId(), m.getPlanId(), m.getAuthorId(), m.getContent(), m.getCreatedAt(), author);
        }
    }

    /** GET /plan/list rows: workspace is {id,name} only and there are no memos. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record ListRow(
            String id,
            String userId,
            String workspaceId,
            String categoryId,
            String rawInput,
            String mode,
            String summary,
            Instant updatedAt,
            Instant createdAt,
            CategoryResponse category,
            WorkspaceBrief workspace,
            UserSummary user,
            List<Item> items) {}

    public record WorkspaceBrief(String id, String name) {}
}
