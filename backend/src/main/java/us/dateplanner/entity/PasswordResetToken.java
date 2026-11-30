package us.dateplanner.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

/** Prisma model `PasswordResetToken` (table "PasswordResetToken"). Identifiers are globally quoted (see application.yml). */
@Entity
@Table(name = "PasswordResetToken")
@Getter
@Setter
@NoArgsConstructor
public class PasswordResetToken {

    @Id
    @UuidGenerator
    private String id;

    private String token;

    private String userId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "userId", insertable = false, updatable = false)
    private User user;

    private Instant expiresAt;

    private Boolean used = false;

    @CreationTimestamp
    private Instant createdAt;
}
