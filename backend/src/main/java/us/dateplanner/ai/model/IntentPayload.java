package us.dateplanner.ai.model;

import java.util.ArrayList;
import java.util.List;

/** intent.interface.ts 의 IntentPayload. mode: date | trip */
public class IntentPayload {
    public String location;
    public String searchLocation;
    public double lat;
    public double lng;
    public String mode;
    public List<ActivityIntent> activities = new ArrayList<>();
    public String startTime;
    public String endTime;
}
