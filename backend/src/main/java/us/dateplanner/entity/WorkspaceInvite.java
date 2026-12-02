package us.dateplanner.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

/** Prisma model `WorkspaceInvite` (table "WorkspaceInvite"). Identifiers are globally quoted (see application.yml). */
@Entity
@Table(name = "WorkspaceInvite")
@Getter
@Setter
@NoArgsConstructor
public class WorkspaceInvite {

    @Id
    @UuidGenerator
    private String id;

    private String workspaceId;

    private String inviterId;

    private String email;

    private String token;

    private String status = "pending";

    private Instant expiresAt;

    private Instant acceptedAt;

    @CreationTimestamp
    private Instant createdAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "workspaceId", insertable = false, updatable = false)
    private Workspace workspace;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "inviterId", insertable = false, updatable = false)
    private User inviter;
}
