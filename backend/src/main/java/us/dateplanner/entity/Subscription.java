package us.dateplanner.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;

/** Prisma model `Subscription` (table "Subscription"). Identifiers are globally quoted (see application.yml). */
@Entity
@Table(name = "Subscription")
@Getter
@Setter
@NoArgsConstructor
public class Subscription {

    @Id
    @UuidGenerator
    private String id;

    private String userId;

    private String planCode = "couple_monthly";

    private String status = "inactive";

    private Instant currentPeriodEnd;

    private Instant graceEndsAt;

    private Instant cancelledAt;

    @CreationTimestamp
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "userId", insertable = false, updatable = false)
    private User user;
}
