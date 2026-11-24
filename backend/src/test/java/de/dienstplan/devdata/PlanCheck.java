package de.dienstplan.devdata;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal hard-rule check, only to prove the generated data is what it claims to be.
 * Not the real rule module (that is M2, with its own unit tests per rule).
 */
final class PlanCheck {

    static final double MIN_REST_HOURS = 11;      // ArbZG
    static final double MAX_HOURS_PER_DAY = 10;   // ArbZG

    static List<Violation> check(FakePlan plan) {
        List<Violation> found = new ArrayList<>();
        for (LocalDate day : plan.days()) {
            for (Requirement r : FakeStaffing.REQUIREMENTS) {
                List<Worker> onDuty = plan.workers().stream().filter(w -> {
                    Entry e = plan.get(w, day);
                    return e != null && e.code().countsForCare() && e.code().category() == r.category()
                            && r.buildings().contains(e.building());
                }).toList();
                int fachkraefte = (int) onDuty.stream().filter(Worker::isFachkraft).count();
                if (onDuty.size() < r.minTotal(day)) {
                    found.add(Violation.minStaff(day, r, onDuty.size(), r.minTotal(day)));
                }
                if (fachkraefte < r.minFachkraft()) {
                    found.add(Violation.minFachkraft(day, r, fachkraefte, r.minFachkraft()));
                }
            }
            for (Worker w : plan.workers()) {
                Entry e = plan.get(w, day);
                if (e == null) {
                    continue;
                }
                if (e.code().fachkraftOnly() && !w.isFachkraft()) {
                    found.add(Violation.qualification(w, day, e.code()));
                }
                if (e.building() != null && !w.buildings().contains(e.building())) {
                    found.add(Violation.building(w, day, e));
                }
                if (e.code().hours() != null && e.code().hours() > MAX_HOURS_PER_DAY) {
                    found.add(Violation.maxHours(w, day, e.code()));
                }
                Double rest = restHours(plan.get(w, day.minusDays(1)), day.minusDays(1), e, day);
                if (rest != null && rest < MIN_REST_HOURS) {
                    found.add(Violation.restTime(w, day, e.code(), rest));
                }
            }
        }
        return found;
    }

    /** Hours between the end of the first entry and the start of the second; null if either has no times. */
    static Double restHours(Entry first, LocalDate firstDay, Entry second, LocalDate secondDay) {
        if (first == null || second == null || !first.code().hasTimes() || !second.code().hasTimes()) {
            return null;
        }
        return Duration.between(first.code().endOn(firstDay), second.code().startOn(secondDay)).toMinutes() / 60.0;
    }

    private PlanCheck() {
    }
}
