package us.dateplanner.admin;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public final class AdminDtos {

    private AdminDtos() {}

    static final String ROLE_MESSAGE = "role must be one of the following values: USER, ADMIN";

    public record UpdateRoleRequest(
            @NotNull(message = ROLE_MESSAGE) @Pattern(regexp = "USER|ADMIN", message = ROLE_MESSAGE) String role) {}

    public record SuspendUserRequest(@NotNull(message = "suspended must be a boolean value") Boolean suspended) {}
}
