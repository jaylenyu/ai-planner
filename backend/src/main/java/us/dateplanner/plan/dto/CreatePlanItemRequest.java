package us.dateplanner.plan.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreatePlanItemRequest(
        @NotNull(message = "updatedAt must be a string")
        @Size(max = 64, message = "updatedAt must be shorter than or equal to 64 characters")
        String updatedAt,
        @NotNull(message = "name must be a string")
        @Size(max = 120, message = "name must be shorter than or equal to 120 characters")
        String name,
        @NotNull(message = "type must be a string")
        @Size(max = 40, message = "type must be shorter than or equal to 40 characters")
        String type,
        @NotNull(message = "time must be a string")
        @Size(max = 60, message = "time must be shorter than or equal to 60 characters")
        String time,
        @NotNull(message = "address must be a string")
        @Size(max = 240, message = "address must be shorter than or equal to 240 characters")
        String address,
        @NotNull(message = "lat must be a number conforming to the specified constraints") Double lat,
        @NotNull(message = "lng must be a number conforming to the specified constraints") Double lng,
        @Size(max = 2048, message = "link must be shorter than or equal to 2048 characters")
        @Pattern(regexp = "(?i)^https?://\\S+$", message = "link must be a URL address")
        String link,
        @Size(max = 40, message = "source must be shorter than or equal to 40 characters")
        String source,
        @DecimalMin(value = "0", message = "distanceFromPrev must not be less than 0") Double distanceFromPrev) {}
