package us.dateplanner.plan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record SavePlanDraftRequest(
        @NotNull(message = "draftId must be a string") String draftId,
        @NotNull(message = "scope must be one of the following values: personal, shared")
        @Pattern(regexp = "personal|shared", message = "scope must be one of the following values: personal, shared")
        String scope,
        String workspaceId) {}
