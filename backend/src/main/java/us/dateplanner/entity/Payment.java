package us.dateplanner.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Map;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

/** Prisma model `Payment` (table "Payment"). Identifiers are globally quoted (see application.yml). */
@Entity
@Table(name = "Payment")
@Getter
@Setter
@NoArgsConstructor
public class Payment {

    @Id
    @UuidGenerator
    private String id;

    private String userId;

    private String subscriptionId;

    private String orderId;

    private String paymentKey;

    private Integer amount;

    private String method;

    private String status = "READY";

    @CreationTimestamp
    private Instant requestedAt;

    private Instant confirmedAt;

    private String failReason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> rawResponse;

    @CreationTimestamp
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "userId", insertable = false, updatable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "subscriptionId", insertable = false, updatable = false)
    private Subscription subscription;
}
