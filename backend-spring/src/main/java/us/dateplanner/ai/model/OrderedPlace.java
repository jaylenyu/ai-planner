package us.dateplanner.ai.model;

/** place.interface.ts 의 OrderedPlace. */
public class OrderedPlace extends PlaceResult {
    public String slotId;
    public int order;
    public String type;
    public double distanceFromPrev;
    public int travelMinutes;
    public Integer anchorMinutes;
    public Boolean required;

    public OrderedPlace() {}

    public OrderedPlace(PlaceResult p) {
        super(p);
    }

    /** JS 의 {...place} 얕은 복사 (PlaceResult 필드 + Ordered 필드 모두) */
    public OrderedPlace(OrderedPlace o) {
        super(o);
        this.slotId = o.slotId;
        this.order = o.order;
        this.type = o.type;
        this.distanceFromPrev = o.distanceFromPrev;
        this.travelMinutes = o.travelMinutes;
        this.anchorMinutes = o.anchorMinutes;
        this.required = o.required;
    }
}
