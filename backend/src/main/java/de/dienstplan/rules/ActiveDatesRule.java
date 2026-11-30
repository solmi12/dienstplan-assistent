package de.dienstplan.rules;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Work only between "Aktiv ab" and "Aktiv bis" of the person (hard, user decision 2026-11-30).
 * <ul>
 *   <li>Only working time counts (code with paid hours); Urlaub, Frei, Wunschfrei outside the dates are not reported.</li>
 *   <li>One violation per person and day, named after the first entry of that day.</li>
 *   <li>A person without dates is always active.</li>
 * </ul>
 */
final class ActiveDatesRule implements Rule {

    static final String TYPE = "ACTIVE_DATES";

    private static final DateTimeFormatter FULL = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    @Override
    public List<Violation> check(Plan plan, RuleSettings settings) {
        List<Violation> violations = new ArrayList<>();
        Set<String> reported = new HashSet<>();
        plan.assignments().stream()
                .filter(a -> a.code().isWorkingTime() && !a.employee().isActiveOn(a.date()))
                .sorted(Comparator.comparing(Assignment::date))
                .forEach(a -> {
                    Employee e = a.employee();
                    if (!reported.add(e.id() + "|" + a.date())) {
                        return;
                    }
                    violations.add(new Violation(TYPE, Strength.HARD, a.date(), e.id(), a.buildingId(),
                            "%s: %s am %s, %s".formatted(e.name(), a.code().code(), GermanText.day(a.date()),
                                    reason(e, a.date()))));
                });
        return violations;
    }

    private static String reason(Employee e, LocalDate day) {
        return e.activeFrom() != null && day.isBefore(e.activeFrom())
                ? "ist dann noch nicht aktiv (Aktiv ab %s)".formatted(e.activeFrom().format(FULL))
                : "ist dann nicht mehr aktiv (Aktiv bis %s)".formatted(e.activeUntil().format(FULL));
    }

}
