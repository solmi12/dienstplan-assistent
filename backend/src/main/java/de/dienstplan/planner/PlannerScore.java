package de.dienstplan.planner;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.api.score.calculator.EasyScoreCalculator;

import de.dienstplan.rules.Employee;

/**
 * Score of a candidate month:
 * <ul>
 *   <li>hard: every open minimum place (= a missing person of the minimum staffing), two places of one person on the
 *       same day, and every hard rule the real rule check finds per person;</li>
 *   <li>medium: questions for the PDL ("kann nur" not confirmed, "Gruppe fehlt"), worse than any soft rule;</li>
 *   <li>soft: soft rules × the PDL's weight (1 if none set) and every open "better" place × the IDEAL_STAFF weight
 *       (hard if the PDL made that rule hard) and every place against the person's confirmed "lieber" × the LIKES
 *       weight or on another station than the home station × the HOME_STATION weight, times the context's repeat factor, plus 1 per place
 *       given to a person who has that day in an earlier variant (so variants differ only where it costs nothing).</li>
 * </ul>
 */
public class PlannerScore implements EasyScoreCalculator<PlannerSolution, HardMediumSoftScore> {

    @Override
    public HardMediumSoftScore calculateScore(PlannerSolution solution) {
        long hard = 0;
        long ask = 0;
        long soft = 0;
        long repeats = 0;
        PlannerContext context = solution.getContext();
        Map<UUID, List<Slot>> slotsOf = new HashMap<>();
        for (Slot slot : solution.getSlots()) {
            if (slot.getEmployee() == null) {
                if (!slot.isIdeal()) {
                    hard++;
                } else if (slot.isIdealHard()) {
                    hard++;
                } else {
                    soft += slot.getIdealWeight();
                }
            } else {
                slotsOf.computeIfAbsent(slot.getEmployee().id(), id -> new ArrayList<>()).add(slot);
                soft += context.wishPenalty(slot.getEmployee(), slot);
                if (context.repeats(slot.getEmployee(), slot.getDay())) {
                    repeats++;
                }
            }
        }
        for (Employee e : context.employees()) {
            List<Slot> own = slotsOf.getOrDefault(e.id(), List.of());
            if (own.size() > 1) {
                own = new ArrayList<>(own);
                own.sort(Comparator.comparingInt(Slot::getId));
                Set<Object> days = new HashSet<>();
                for (Slot s : own) {
                    if (!days.add(s.getDay())) {
                        hard++; // one entry per person and day
                    }
                }
            }
            PlannerContext.PersonScore score = context.score(e, own);
            hard += score.hard();
            ask += score.ask();
            soft += score.soft();
        }
        return HardMediumSoftScore.of(-hard, -ask, -(soft * context.repeatFactor() + repeats));
    }
}
