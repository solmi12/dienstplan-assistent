package de.dienstplan.rules;

import java.util.Comparator;
import java.util.List;

/** Runs every rule of the catalogue on a plan. Entry point of the module. */
public final class RuleChecker {

    private static final Comparator<Violation> ORDER = Comparator
            .comparing(Violation::date)
            .thenComparing(Violation::rule)
            .thenComparing(Violation::message);

    private final List<Rule> rules;

    public RuleChecker() {
        this(List.of(new RestTimeRule(), new MaxHoursPerDayRule(), new StaffingRule(),
                new AllowedGroupRule(), new CanOnlyRule()));
    }

    RuleChecker(List<Rule> rules) {
        this.rules = List.copyOf(rules);
    }

    /** Every violation, sorted by date, then rule type. Empty list = the plan keeps all rules. */
    public List<Violation> check(Plan plan, RuleSettings settings) {
        return rules.stream()
                .flatMap(rule -> rule.check(plan, settings).stream())
                .sorted(ORDER)
                .toList();
    }
}
