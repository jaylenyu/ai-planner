package us.dateplanner.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.UuidGenerator;

/** Prisma model `PlanItem` (table "PlanItem"). Identifiers are globally quoted (see application.yml). */
@Entity
@Table(name = "PlanItem")
@Getter
@Setter
@NoArgsConstructor
public class PlanItem {

    @Id
    @UuidGenerator
    private String id;

    private String planId;

    private Integer order;

    private String name;

    private Double lat;

    private Double lng;

    private String type;

    private String time;

    private String address = "";

    private String link;

    private String source;

    private Double distanceFromPrev;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "planId", insertable = false, updatable = false)
    private Plan plan;
}
