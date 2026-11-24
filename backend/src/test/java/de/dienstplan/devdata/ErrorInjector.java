package de.dienstplan.devdata;

import static de.dienstplan.devdata.FakeLegend.*;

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
        expected.add(helferOnFachkraftNight(plan, 24));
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

    /** Night: the Fachkraft and a Helfer swap codes, so a Helfer works NFK. */
    private static Violation helferOnFachkraftNight(FakePlan plan, int fromDay) {
        for (LocalDate day : daysFrom(plan, fromDay)) {
            Worker fachkraft = null;
            Worker helfer = null;
            for (Worker w : plan.workers()) {
                Entry e = plan.get(w, day);
                if (e != null && e.code() == NFK) {
                    fachkraft = w;
                } else if (e != null && e.code() == N && !w.isFachkraft()) {
                    helfer = w;
                }
            }
            if (fachkraft != null && helfer != null
                    && fachkraft.buildings().contains(plan.get(helfer, day).building())) {
                Building helferBuilding = plan.get(helfer, day).building();
                plan.set(fachkraft, day, Entry.planned(N, helferBuilding));
                plan.set(helfer, day, Entry.planned(NFK, helferBuilding));
                return Violation.qualification(helfer, day, NFK);
            }
        }
        throw new IllegalStateException("No place found for a qualification error");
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
