package us.dateplanner.category.dto;

import java.time.Instant;
import us.dateplanner.entity.Category;

/** Prisma Category row. */
public record CategoryResponse(
        String id, String userId, String name, String color, Instant createdAt, Instant updatedAt) {

    public static CategoryResponse of(Category c) {
        return c == null
                ? null
                : new CategoryResponse(c.getId(), c.getUserId(), c.getName(), c.getColor(), c.getCreatedAt(), c.getUpdatedAt());
    }
}
