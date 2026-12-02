package us.dateplanner.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

/** Prisma model `User` (table "User"). Identifiers are globally quoted (see application.yml). */
@Entity
@Table(name = "User")
@Getter
@Setter
@NoArgsConstructor
public class User {

    @Id
    @UuidGenerator
    private String id;

    private String email;

    private String nickname;

    private String password;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    private Role role = Role.USER;

    private Boolean adminReadOnly = false;

    private Boolean isSuspended = false;

    private Instant lastLoginAt;

    private String googleId;

    private String kakaoId;

    private String naverId;

    private Boolean emailVerified = false;

    private Instant deletedAt;

    private Boolean inAppNotificationsEnabled = true;

    private Boolean emailNotificationsEnabled = true;

    @CreationTimestamp
    private Instant createdAt;
}
