package us.dateplanner.plan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreatePlanMemoRequest(
        @NotNull(message = "content must be a string")
        @Size(min = 1, message = "content must be longer than or equal to 1 characters")
        @Size(max = 500, message = "content must be shorter than or equal to 500 characters")
        String content) {}
