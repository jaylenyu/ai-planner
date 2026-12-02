package us.dateplanner.security;

/** Principal placed in the SecurityContext (mirrors Nest's request.user from JwtStrategy.validate). */
public record AuthenticatedUser(String userId, String email, String nickname, String role, boolean adminReadOnly) {

    /**
     * The shared public demo login is the read-only ADMIN account. The flag comes from the DB row (loaded by
     * JwtAuthenticationFilter), never from a token claim, so tampering with a token cannot turn masking off.
     */
    public boolean publicDemo() {
        return adminReadOnly;
    }
}
