package us.dateplanner.security;

/** Principal placed in the SecurityContext (mirrors Nest's request.user from JwtStrategy.validate). */
public record AuthenticatedUser(String userId, String email, String nickname, String role, boolean adminReadOnly) {}
