package us.dateplanner.plan.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.NotNull;

/** summary / categoryId: absent = keep, explicit null = clear (see UpdatePlanItemRequest). */
public class UpdatePlanRequest {

    @NotNull(message = "updatedAt must be a string")
    private String updatedAt;

    private String summary;
    private boolean summaryPresent;
    private String categoryId;
    private boolean categoryIdPresent;

    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; this.summaryPresent = true; }
    public String getCategoryId() { return categoryId; }
    public void setCategoryId(String categoryId) { this.categoryId = categoryId; this.categoryIdPresent = true; }

    @JsonIgnore public boolean isSummaryPresent() { return summaryPresent; }
    @JsonIgnore public boolean isCategoryIdPresent() { return categoryIdPresent; }
}
