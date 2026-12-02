package us.dateplanner.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

/** Prisma model `PlanMemo` (table "PlanMemo"). Identifiers are globally quoted (see application.yml). */
@Entity
@Table(name = "PlanMemo")
@Getter
@Setter
@NoArgsConstructor
public class PlanMemo {

    @Id
    @UuidGenerator
    private String id;

    private String planId;

    private String authorId;

    private String content;

    @CreationTimestamp
    private Instant createdAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "planId", insertable = false, updatable = false)
    private Plan plan;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "authorId", insertable = false, updatable = false)
    private User author;
}
