package us.dateplanner.plan.dto;

import jakarta.validation.constraints.NotNull;

/** Body of POST :id/share and DELETE :id/items/:itemId (SharePlanDto / DeletePlanItemDto). */
public record UpdatedAtRequest(@NotNull(message = "updatedAt must be a string") String updatedAt) {}
