package de.dienstplan.rules;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * ArbZG: at least {@link RuleSettings#restTimeHours()} hours of rest between two working days.
 * A working day runs from the start of its first entry to the end of its last one, so the gap inside
 * a split shift (GD 06:45-10:45 | 15:00-20:45) or between two entries of the same day is not rest time.
 * A night counts for the day it starts. Entries without paid hours (UR, X, WF) are not working time.
 * Overlapping days (e.g. F6 right after a night) are reported too.
 */
final class RestTimeRule implements Rule {

    static final String TYPE = "REST_TIME";

    /** One person's working day: first entry starts, last entry ends. */
    private record WorkDay(Assignment first, Assignment last, LocalDateTime start, LocalDateTime end) {
    }

    @Override
    public List<Violation> check(Plan plan, RuleSettings settings) {
        List<Violation> violations = new ArrayList<>();
        for (Employee employee : plan.employees()) {
            List<WorkDay> days = workDays(plan.assignmentsOf(employee));
            for (int i = 1; i < days.size(); i++) {
                WorkDay before = days.get(i - 1);
                WorkDay next = days.get(i);
                double rest = Duration.between(before.end(), next.start()).toMinutes() / 60.0;
                if (rest < settings.restTimeHours()) {
                    violations.add(new Violation(TYPE, Strength.HARD, next.first().date(), employee.id(),
                            next.first().buildingId(),
                            "%s: nur %s Ruhezeit zwischen %s (%s) und %s (%s), mindestens %s".formatted(
                                    employee.name(), GermanText.hours(Math.max(rest, 0)),
                                    before.last().code().code(), GermanText.day(before.last().date()),
                                    next.first().code().code(), GermanText.day(next.first().date()),
                                    GermanText.hours(settings.restTimeHours()))));
                }
            }
        }
        return violations;
    }

    private static List<WorkDay> workDays(List<Assignment> assignments) {
        Map<LocalDate, List<Assignment>> byDay = new TreeMap<>();
        for (Assignment a : assignments) {
            if (a.code().isWorkingTime()) {
                byDay.computeIfAbsent(a.date(), d -> new ArrayList<>()).add(a);
            }
        }
        List<WorkDay> days = new ArrayList<>();
        for (List<Assignment> entries : byDay.values()) {
            Assignment first = entries.stream().min(Comparator.comparing(a -> a.code().startOn(a.date()))).orElseThrow();
            Assignment last = entries.stream().max(Comparator.comparing(a -> a.code().endOn(a.date()))).orElseThrow();
            days.add(new WorkDay(first, last, first.code().startOn(first.date()), last.code().endOn(last.date())));
        }
        return days;
    }
}
