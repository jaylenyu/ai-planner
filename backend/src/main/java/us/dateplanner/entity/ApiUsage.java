package us.dateplanner.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

/** Prisma model `ApiUsage` (table "ApiUsage"). Identifiers are globally quoted (see application.yml). */
@Entity
@Table(name = "ApiUsage")
@Getter
@Setter
@NoArgsConstructor
public class ApiUsage {

    @Id
    @UuidGenerator
    private String id;

    private String userId = "anonymous";

    private String ipAddress;

    private String userAgent;

    private String endpoint;

    private Double cost = 0.0;

    @CreationTimestamp
    private Instant timestamp;
}
