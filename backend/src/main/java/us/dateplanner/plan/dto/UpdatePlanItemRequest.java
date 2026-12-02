package us.dateplanner.plan.dto;

import jakarta.validation.constraints.Pattern;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * link / source / distanceFromPrev distinguish "absent" (keep) from explicit null (clear), like the
 * original `undefined` vs `null` handling; setters are only invoked by Jackson for keys that are present.
 */
public class UpdatePlanItemRequest {

    @NotNull(message = "updatedAt must be a string")
    @Size(max = 64, message = "updatedAt must be shorter than or equal to 64 characters")
    private String updatedAt;

    @Size(max = 120, message = "name must be shorter than or equal to 120 characters")
    private String name;

    @Size(max = 40, message = "type must be shorter than or equal to 40 characters")
    private String type;

    @Size(max = 60, message = "time must be shorter than or equal to 60 characters")
    private String time;

    @Size(max = 240, message = "address must be shorter than or equal to 240 characters")
    private String address;

    private Double lat;
    private Double lng;

    @Size(max = 2048, message = "link must be shorter than or equal to 2048 characters")
    @Pattern(regexp = "(?i)^https?://\\S+$", message = "link must be a URL address")
    private String link;
    private boolean linkPresent;
    @Size(max = 40, message = "source must be shorter than or equal to 40 characters")
    private String source;
    private boolean sourcePresent;

    @DecimalMin(value = "0", message = "distanceFromPrev must not be less than 0")
    private Double distanceFromPrev;

    private boolean distanceFromPrevPresent;

    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getTime() { return time; }
    public void setTime(String time) { this.time = time; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public Double getLat() { return lat; }
    public void setLat(Double lat) { this.lat = lat; }
    public Double getLng() { return lng; }
    public void setLng(Double lng) { this.lng = lng; }

    public String getLink() { return link; }
    public void setLink(String link) { this.link = link; this.linkPresent = true; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; this.sourcePresent = true; }
    public Double getDistanceFromPrev() { return distanceFromPrev; }
    public void setDistanceFromPrev(Double v) { this.distanceFromPrev = v; this.distanceFromPrevPresent = true; }

    @JsonIgnore public boolean isLinkPresent() { return linkPresent; }
    @JsonIgnore public boolean isSourcePresent() { return sourcePresent; }
    @JsonIgnore public boolean isDistanceFromPrevPresent() { return distanceFromPrevPresent; }
}
