package us.dateplanner.plan;

import us.dateplanner.plan.dto.PlanResponse;

/** 409 whose body is {message, currentPlan} (Nest ConflictException with an object). */
public class PlanConflictException extends RuntimeException {

    public static final String MESSAGE = "다른 기기에서 플랜이 수정되었습니다. 다시 불러와주세요.";

    private final transient PlanResponse currentPlan;

    public PlanConflictException(PlanResponse currentPlan) {
        super(MESSAGE);
        this.currentPlan = currentPlan;
    }

    public PlanResponse getCurrentPlan() {
        return currentPlan;
    }
}
