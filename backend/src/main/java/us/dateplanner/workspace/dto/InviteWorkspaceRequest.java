package us.dateplanner.workspace.dto;

import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;

public record InviteWorkspaceRequest(
        @NotNull(message = "email must be an email")
        @Email(message = "email must be an email")
        @Size(max = 254, message = "email must be shorter than or equal to 254 characters")
        String email) {}
