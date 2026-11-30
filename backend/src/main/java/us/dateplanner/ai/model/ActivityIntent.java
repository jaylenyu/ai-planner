package us.dateplanner.ai.model;

/** intent.interface.ts 의 ActivityIntent. type: food | cafe | activity | attraction | rest */
public class ActivityIntent {
    public String slotId;
    public String type;
    public String naverQuery;
    public String slotQuery;
    public String subtype;
    public Integer anchorMinutes;
    public Boolean orderLocked;
    public Boolean required;

    public ActivityIntent() {}

    public ActivityIntent(String slotId, String type, String slotQuery, String naverQuery) {
        this.slotId = slotId;
        this.type = type;
        this.slotQuery = slotQuery;
        this.naverQuery = naverQuery;
    }
}
