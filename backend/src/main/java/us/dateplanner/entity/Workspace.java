package us.dateplanner.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;

/** Prisma model `Workspace` (table "Workspace"). Identifiers are globally quoted (see application.yml). */
@Entity
@Table(name = "Workspace")
@Getter
@Setter
@NoArgsConstructor
public class Workspace {

    @Id
    @UuidGenerator
    private String id;

    private String name = "우리 일정";

    private String ownerId;

    @CreationTimestamp
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ownerId", insertable = false, updatable = false)
    private User owner;
}
