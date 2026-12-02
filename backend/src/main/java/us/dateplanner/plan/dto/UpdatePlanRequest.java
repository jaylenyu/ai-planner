package us.dateplanner.plan.dto;

import jakarta.validation.constraints.Size;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.NotNull;

/** summary / categoryId: absent = keep, explicit null = clear (see UpdatePlanItemRequest). */
public class UpdatePlanRequest {

    @NotNull(message = "updatedAt must be a string")
    @Size(max = 64, message = "updatedAt must be shorter than or equal to 64 characters")
    private String updatedAt;

    @Size(max = 2000, message = "summary must be shorter than or equal to 2000 characters")
    private String summary;
    private boolean summaryPresent;
    @Size(max = 64, message = "categoryId must be shorter than or equal to 64 characters")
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
