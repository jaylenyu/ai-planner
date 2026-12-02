package us.dateplanner.ai.model;

import java.util.ArrayList;
import java.util.List;

/**
 * intent.interface.ts 의 RequestedCounts.
 * JS 객체의 Object.entries 는 키가 처음 대입된 순서를 따르고 extract-intent 가 그 순서로 슬롯을 만들기 때문에,
 * set() 으로 처음 대입된 순서를 order 에 기록한다.
 */
public class RequestedCounts {
    public Integer food;
    public Integer cafe;
    public Integer activity;
    public Integer attraction;
    public Integer rest;

    /** 키가 처음 대입된 순서 (food|cafe|activity|attraction|rest). */
    public final List<String> order = new ArrayList<>();

    public void set(String type, int count) {
        switch (type) {
            case "food" -> food = count;
            case "cafe" -> cafe = count;
            case "activity" -> activity = count;
            case "attraction" -> attraction = count;
            case "rest" -> rest = count;
            default -> throw new IllegalArgumentException(type);
        }
        if (!order.contains(type)) order.add(type);
    }

    public Integer get(String type) {
        return switch (type) {
            case "food" -> food;
            case "cafe" -> cafe;
            case "activity" -> activity;
            case "attraction" -> attraction;
            case "rest" -> rest;
            default -> null;
        };
    }

    public boolean isEmpty() {
        return order.isEmpty();
    }
}
