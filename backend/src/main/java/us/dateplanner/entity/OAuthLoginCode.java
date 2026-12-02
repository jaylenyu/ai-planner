package us.dateplanner.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

/** Prisma model `OAuthLoginCode` (table "OAuthLoginCode"): one-time OAuth login exchange code (SHA-256 hash). */
@Entity
@Table(name = "OAuthLoginCode")
@Getter
@Setter
@NoArgsConstructor
public class OAuthLoginCode {

    @Id
    @UuidGenerator
    private String id;

    private String code;

    private String userId;

    private Instant expiresAt;

    @CreationTimestamp
    private Instant createdAt;
}
