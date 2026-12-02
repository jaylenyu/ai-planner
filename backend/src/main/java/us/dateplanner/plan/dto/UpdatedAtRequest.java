package us.dateplanner.plan.dto;

import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotNull;

/** Body of POST :id/share and DELETE :id/items/:itemId (SharePlanDto / DeletePlanItemDto). */
public record UpdatedAtRequest(
        @NotNull(message = "updatedAt must be a string")
        @Size(max = 64, message = "updatedAt must be shorter than or equal to 64 characters")
        String updatedAt) {}
