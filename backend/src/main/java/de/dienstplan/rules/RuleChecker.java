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
                new AllowedGroupRule(), new CanOnlyRule(), new FixedEntryRule(),
                new AllowedBuildingRule(), new ActiveDatesRule(), new WeekendsRule(), new HoursNearSollRule(), new TemplateRules()));
    }

    RuleChecker(List<Rule> rules) {
        this.rules = List.copyOf(rules);
    }

    /**
     * Every violation of the active rules, sorted by date, then rule type.
     * Empty list = the plan keeps all active rules.
     */
    public List<Violation> check(Plan plan, RuleSettings settings) {
        return rules.stream()
                .flatMap(rule -> rule.check(plan, settings).stream())
                .filter(v -> settings.isActive(v.rule()))
                .map(v -> withStrength(v, settings.strengthOf(v.rule(), v.strength())))
                .sorted(ORDER)
                .toList();
    }

    private static Violation withStrength(Violation v, Strength strength) {
        return strength == v.strength() ? v
                : new Violation(v.rule(), strength, v.date(), v.employeeId(), v.buildingId(), v.message(), v.hint());
    }
}
