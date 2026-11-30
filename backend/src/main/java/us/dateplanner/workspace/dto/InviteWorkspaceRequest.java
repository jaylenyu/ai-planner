package us.dateplanner.workspace.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;

public record InviteWorkspaceRequest(
        @NotNull(message = "email must be an email") @Email(message = "email must be an email") String email) {}
