package us.dateplanner.ai.model;

import java.util.ArrayList;
import java.util.List;

/**
 * intent.interface.ts 의 ParsedInput.
 * timeOfDay: morning | afternoon | evening | full-day,
 * themes: seaside|nature|photo|nightView|shopping,
 * stylePresets: romantic|safeDate|healing|active|familyFriendly|unique,
 * fillerStrategy: default|food-heavy|cafe-heavy|active|calm
 */
public class ParsedInput {
    public String location;
    public List<String> activities = new ArrayList<>();
    public String timeOfDay;
    public List<String> preferences = new ArrayList<>();
    public List<ActivitySlot> flow;
    public List<String> themes;
    public List<String> stylePresets;
    public SoftConstraints softConstraints;
    public RequestedCounts requestedCounts;
    public String fillerStrategy;
    public Boolean chainPenalty;
    public List<String> unsupportedHints;
}
