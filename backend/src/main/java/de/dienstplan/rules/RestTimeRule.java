package de.dienstplan.rules;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * ArbZG: at least {@link RuleSettings#restTimeHours()} hours between the end of one working-time
 * entry and the start of the next (shifts, administration, school). Entries without times (UR, X, WF)
 * are not working time. Overlapping entries are reported too.
 */
final class RestTimeRule implements Rule {

    static final String TYPE = "REST_TIME";

    @Override
    public List<Violation> check(Plan plan, RuleSettings settings) {
        List<Violation> violations = new ArrayList<>();
        for (Employee employee : plan.employees()) {
            List<Assignment> worked = plan.assignmentsOf(employee).stream()
                    .filter(a -> a.code().hasTimes())
                    .sorted(Comparator.comparing(a -> a.code().startOn(a.date())))
                    .toList();
            for (int i = 1; i < worked.size(); i++) {
                Assignment before = worked.get(i - 1);
                Assignment next = worked.get(i);
                double rest = Duration.between(before.code().endOn(before.date()), next.code().startOn(next.date()))
                        .toMinutes() / 60.0;
                if (rest < settings.restTimeHours()) {
                    violations.add(new Violation(TYPE, Strength.HARD, next.date(), employee.id(), next.buildingId(),
                            "%s: nur %s Ruhezeit zwischen %s (%s) und %s (%s), mindestens %s".formatted(
                                    employee.name(), GermanText.hours(Math.max(rest, 0)),
                                    before.code().code(), GermanText.day(before.date()),
                                    next.code().code(), GermanText.day(next.date()),
                                    GermanText.hours(settings.restTimeHours()))));
                }
            }
        }
        return violations;
    }
}
