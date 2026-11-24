package de.dienstplan.devdata;

import java.time.LocalDate;
import java.util.Locale;

/** A broken hard rule, with a German message like the PDL would read it. */
record Violation(Type type, LocalDate date, String where, String worker, String message) {

    enum Type { MIN_STAFF, MIN_FACHKRAFT, REST_TIME, QUALIFICATION, BUILDING, MAX_HOURS_PER_DAY }

    static Violation minStaff(LocalDate day, Requirement r, int actual, int min) {
        return new Violation(Type.MIN_STAFF, day, r.label(), null,
                "%s, %s: nur %d von %d Pflegekräften".formatted(FakePlan.dayLabel(day), r.label(), actual, min));
    }

    static Violation minFachkraft(LocalDate day, Requirement r, int actual, int min) {
        String text = actual == 0 ? "keine Fachkraft" : "nur %d von %d Fachkräften".formatted(actual, min);
        return new Violation(Type.MIN_FACHKRAFT, day, r.label(), null,
                "%s, %s: %s".formatted(FakePlan.dayLabel(day), r.label(), text));
    }

    static Violation restTime(Worker w, LocalDate day, ShiftCode code, double restHours) {
        return new Violation(Type.REST_TIME, day, null, w.name(),
                "%s: nur %s h Ruhezeit vor %s am %s".formatted(w.name(), hours(restHours), code.code(), FakePlan.dayLabel(day)));
    }

    static Violation qualification(Worker w, LocalDate day, ShiftCode code) {
        return new Violation(Type.QUALIFICATION, day, null, w.name(),
                "%s: %s am %s ist ein Fachkraft-Dienst, %s ist %s".formatted(
                        w.name(), code.code(), FakePlan.dayLabel(day), w.name(), w.qualification().label));
    }

    static Violation building(Worker w, LocalDate day, Entry e) {
        return new Violation(Type.BUILDING, day, e.building().label, w.name(),
                "%s: darf nicht im %s arbeiten (%s am %s)".formatted(
                        w.name(), e.building().label, e.cellText(), FakePlan.dayLabel(day)));
    }

    static Violation maxHours(Worker w, LocalDate day, ShiftCode code) {
        return new Violation(Type.MAX_HOURS_PER_DAY, day, null, w.name(),
                "%s: %s h am %s, erlaubt sind %s h".formatted(
                        w.name(), hours(code.hours()), FakePlan.dayLabel(day), hours(PlanCheck.MAX_HOURS_PER_DAY)));
    }

    private static String hours(double h) {
        return String.format(Locale.GERMAN, "%.2f", h);
    }
}
