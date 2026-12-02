package us.dateplanner.plan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record GeneratePlanRequest(
        @NotNull(message = "rawInput must be a string")
        @Size(min = 5, message = "입력이 너무 짧습니다. 좀 더 자세히 알려주세요.")
        @Size(max = 500, message = "입력이 너무 깁니다. 500자 이내로 작성해주세요.")
        String rawInput,
        @NotNull(message = "mode must be one of the following values: date, trip")
        @Pattern(regexp = "date|trip", message = "mode must be one of the following values: date, trip")
        String mode,
        @Size(max = 64, message = "workspaceId must be shorter than or equal to 64 characters")
        String workspaceId) {}
