package us.dateplanner.category.dto;

import jakarta.validation.constraints.Size;

public record UpdateCategoryRequest(
        @Size(max = 30, message = "name must be shorter than or equal to 30 characters") String name,
        String color) {}
