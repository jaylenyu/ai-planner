package us.dateplanner.common;

import us.dateplanner.entity.User;

/** Prisma `select: { id, email, nickname }` of a User. */
public record UserSummary(String id, String email, String nickname) {

    public static UserSummary of(User user) {
        return user == null ? null : new UserSummary(user.getId(), user.getEmail(), user.getNickname());
    }
}
