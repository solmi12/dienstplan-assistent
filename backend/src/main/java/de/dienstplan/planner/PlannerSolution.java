package de.dienstplan.planner;

import java.util.List;

import ai.timefold.solver.core.api.domain.solution.PlanningEntityCollectionProperty;
import ai.timefold.solver.core.api.domain.solution.PlanningScore;
import ai.timefold.solver.core.api.domain.solution.PlanningSolution;
import ai.timefold.solver.core.api.score.HardMediumSoftScore;

/** The month to fill: the open places and everything fixed around them ({@link PlannerContext}). */
@PlanningSolution
public class PlannerSolution {

    @PlanningEntityCollectionProperty
    private List<Slot> slots;

    @PlanningScore
    private HardMediumSoftScore score;

    private PlannerContext context;

    /** For Timefold (cloning). */
    public PlannerSolution() {
    }

    PlannerSolution(List<Slot> slots, PlannerContext context) {
        this.slots = slots;
        this.context = context;
    }

    public List<Slot> getSlots() {
        return slots;
    }

    public HardMediumSoftScore getScore() {
        return score;
    }

    public void setScore(HardMediumSoftScore score) {
        this.score = score;
    }

    public PlannerContext getContext() {
        return context;
    }
}
