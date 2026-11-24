package de.dienstplan.rules;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * ArbZG: at most {@link RuleSettings#maxHoursPerDay()} working hours per person and day, using the
 * hours from the legend. A night shift counts on the day it starts. Urlaub (no hours) is not work.
 */
final class MaxHoursPerDayRule implements Rule {

    static final String TYPE = "MAX_HOURS_PER_DAY";

    @Override
    public List<Violation> check(Plan plan, RuleSettings settings) {
        List<Violation> violations = new ArrayList<>();
        for (Employee employee : plan.employees()) {
            Map<LocalDate, BigDecimal> hoursPerDay = new TreeMap<>();
            for (Assignment a : plan.assignmentsOf(employee)) {
                if (a.code().hasTimes() && a.code().hours() != null) {
                    hoursPerDay.merge(a.date(), a.code().hours(), BigDecimal::add);
                }
            }
            hoursPerDay.forEach((day, hours) -> {
                if (hours.doubleValue() > settings.maxHoursPerDay()) {
                    violations.add(new Violation(TYPE, Strength.HARD, day, employee.id(), null,
                            "%s: %s am %s, erlaubt sind höchstens %s".formatted(employee.name(),
                                    GermanText.hours(hours.doubleValue()), GermanText.day(day),
                                    GermanText.hours(settings.maxHoursPerDay()))));
                }
            });
        }
        return violations;
    }
}
