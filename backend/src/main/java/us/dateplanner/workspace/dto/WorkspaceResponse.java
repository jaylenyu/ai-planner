package us.dateplanner.workspace.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import us.dateplanner.common.UserSummary;
import us.dateplanner.entity.Workspace;
import us.dateplanner.entity.WorkspaceInvite;
import us.dateplanner.entity.WorkspaceMember;

/** Prisma workspace with members{user{id,email,nickname}} and invites. */
public record WorkspaceResponse(
        String id,
        String name,
        String ownerId,
        Instant createdAt,
        Instant updatedAt,
        List<Member> members,
        List<Invite> invites) {

    public record Member(String id, String workspaceId, String userId, String role, Instant joinedAt, UserSummary user) {

        public static Member of(WorkspaceMember m) {
            return new Member(m.getId(), m.getWorkspaceId(), m.getUserId(), m.getRole(), m.getJoinedAt(), UserSummary.of(m.getUser()));
        }
    }

    public record Invite(
            String id,
            String workspaceId,
            String inviterId,
            String email,
            String token,
            String status,
            Instant expiresAt,
            Instant acceptedAt,
            Instant createdAt) {

        public static Invite of(WorkspaceInvite i) {
            return new Invite(i.getId(), i.getWorkspaceId(), i.getInviterId(), i.getEmail(), i.getToken(), i.getStatus(),
                    i.getExpiresAt(), i.getAcceptedAt(), i.getCreatedAt());
        }
    }

    public static WorkspaceResponse of(Workspace w, List<WorkspaceMember> members, List<WorkspaceInvite> invites) {
        return new WorkspaceResponse(w.getId(), w.getName(), w.getOwnerId(), w.getCreatedAt(), w.getUpdatedAt(),
                members.stream().map(Member::of).toList(), invites.stream().map(Invite::of).toList());
    }

    /** `{ workspace, role }`, or `{ workspace: null }` (no role key) when the user has no workspace. */
    public record Mine(WorkspaceResponse workspace, @JsonInclude(JsonInclude.Include.NON_NULL) String role) {}

    public record Invited(Invite invite, String inviteUrl) {}
}
