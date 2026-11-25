package de.dienstplan.devdata;

import static de.dienstplan.devdata.CsvLegend.*;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Makes the "mit Fehlern" variant: a copy of a clean plan with four known hard-rule violations,
 * one per type, on different days. The rule check in M2 must find exactly these.
 */
final class ErrorInjector {

    record Result(FakePlan plan, List<Violation> expected) {
    }

    static Result inject(FakePlan clean) {
        FakePlan plan = clean.copy();
        List<Violation> expected = new ArrayList<>();
        expected.add(restTimeTooShort(plan, 3));
        expected.add(noFachkraftInFrueh(plan, 10));
        expected.add(understaffedSpaet(plan, 17));
        expected.add(wrongBuilding(plan, 24));
        return new Result(plan, expected);
    }

    /** Spät, then Früh next morning: about 9 h rest instead of 11. */
    private static Violation restTimeTooShort(FakePlan plan, int fromDay) {
        for (LocalDate day : daysFrom(plan, fromDay)) {
            LocalDate next = day.plusDays(1);
            for (Worker w : dayWorkers(plan)) {
                Entry today = plan.get(w, day);
                Entry tomorrow = plan.get(w, next);
                if (today != null && (today.code() == S || today.code() == SLA)
                        && tomorrow != null && tomorrow.code() == X && !tomorrow.locked()) {
                    Entry early = Entry.planned(F6, w.home());
                    plan.set(w, next, early);
                    return Violation.restTime(w, next, F6, PlanCheck.restHours(today, day, early, next));
                }
            }
        }
        throw new IllegalStateException("No place found for a rest-time error");
    }

    /** Früh Altbau: the only Fachkraft goes home, a free Helfer comes instead. */
    private static Violation noFachkraftInFrueh(FakePlan plan, int fromDay) {
        Requirement r = FakeStaffing.find(ShiftCategory.FRUEH, Building.AB);
        for (LocalDate day : daysFrom(plan, fromDay)) {
            List<Worker> fachkraefte = onDuty(plan, day, r).filter(Worker::isFachkraft).toList();
            if (fachkraefte.size() != 1) {
                continue;
            }
            Entry early = Entry.planned(F6, Building.AB);
            for (Worker helfer : dayWorkers(plan)) {
                Entry e = plan.get(helfer, day);
                Double rest = PlanCheck.restHours(plan.get(helfer, day.minusDays(1)), day.minusDays(1), early, day);
                if (!helfer.isFachkraft() && helfer.buildings().contains(Building.AB)
                        && e != null && e.code() == X && !e.locked()
                        && (rest == null || rest >= PlanCheck.MIN_REST_HOURS)) {
                    plan.set(fachkraefte.get(0), day, Entry.planned(X, null));
                    plan.set(helfer, day, early);
                    return Violation.minFachkraft(day, r, 0, r.minFachkraft());
                }
            }
        }
        throw new IllegalStateException("No place found for a missing-Fachkraft error");
    }

    /** Spät Neubau: one Helfer is removed, the Fachkraft stays. */
    private static Violation understaffedSpaet(FakePlan plan, int fromDay) {
        Requirement r = FakeStaffing.find(ShiftCategory.SPAET, Building.NB);
        for (LocalDate day : daysFrom(plan, fromDay)) {
            List<Worker> staff = onDuty(plan, day, r).toList();
            if (staff.size() != r.minTotal(day) || staff.stream().filter(Worker::isFachkraft).count() < 1) {
                continue;
            }
            for (Worker w : staff) {
                if (!w.isFachkraft()) {
                    plan.set(w, day, Entry.planned(X, null));
                    return Violation.minStaff(day, r, staff.size() - 1, r.minTotal(day));
                }
            }
        }
        throw new IllegalStateException("No place found for an understaffing error");
    }

    /**
     * Someone who may only work in Altbau is put into the Neubau for the same shift. Only where the
     * Altbau shift has more than its minimum and keeps a Fachkraft, so this is the only violation.
     */
    private static Violation wrongBuilding(FakePlan plan, int fromDay) {
        for (LocalDate day : daysFrom(plan, fromDay)) {
            for (ShiftCategory category : new ShiftCategory[] {ShiftCategory.FRUEH, ShiftCategory.SPAET}) {
                Requirement r = FakeStaffing.find(category, Building.AB);
                List<Worker> staff = onDuty(plan, day, r).toList();
                long fachkraefte = staff.stream().filter(Worker::isFachkraft).count();
                if (staff.size() <= r.minTotal(day)) {
                    continue;
                }
                for (Worker w : staff) {
                    if (!w.buildings().contains(Building.NB) && (!w.isFachkraft() || fachkraefte > r.minFachkraft())) {
                        Entry moved = Entry.planned(plan.get(w, day).code(), Building.NB);
                        plan.set(w, day, moved);
                        return Violation.building(w, day, moved);
                    }
                }
            }
        }
        throw new IllegalStateException("No place found for a building error");
    }

    private static List<LocalDate> daysFrom(FakePlan plan, int fromDay) {
        return plan.days().stream().filter(d -> d.getDayOfMonth() >= fromDay).toList();
    }

    private static List<Worker> dayWorkers(FakePlan plan) {
        return plan.workers().stream().filter(w -> w.duty() == Worker.Duty.DAY).toList();
    }

    private static Stream<Worker> onDuty(FakePlan plan, LocalDate day, Requirement r) {
        return plan.workers().stream().filter(w -> {
            Entry e = plan.get(w, day);
            return e != null && e.code().countsForCare() && e.code().category() == r.category()
                    && r.buildings().contains(e.building());
        });
    }

    private ErrorInjector() {
    }
}
