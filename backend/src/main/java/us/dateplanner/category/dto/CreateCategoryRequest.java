package us.dateplanner.category.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateCategoryRequest(
        @NotNull(message = "name must be a string")
        @Size(max = 30, message = "name must be shorter than or equal to 30 characters")
        String name,
        @Pattern(regexp = "#[0-9a-fA-F]{6}", message = "color must be a #RRGGBB hex color")
        String color) {}
