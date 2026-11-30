package us.dateplanner.workspace.dto;

import jakarta.validation.constraints.Size;

public record CreateWorkspaceRequest(
        @Size(max = 40, message = "name must be shorter than or equal to 40 characters") String name) {}
