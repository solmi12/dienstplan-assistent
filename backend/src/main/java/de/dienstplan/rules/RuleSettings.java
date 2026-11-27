package de.dienstplan.rules;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The numbers the PDL sets for the rule catalogue ("rules are data, not code").
 * Defaults follow the project plan; ArbZG values are the legal limits. The PDL may change every number
 * and turn every rule off, the ArbZG rules too (user decision 2026-11-25); the defaults are the law.
 *
 * @param restTimeHours       minimum rest between two shifts (ArbZG: 11)
 * @param maxHoursPerDay      maximum paid hours on one day (ArbZG: 10)
 * @param requirements        minimum staffing per building, weekday and shift; none by default
 *                            (the PDL sets them, never guessed)
 * @param azubiCountsAsHelfer whether an Azubi counts as Helfer for staffing (PDL decides). Default true
 *                            (user decision 2026-11-25). An Azubi never counts as Fachkraft
 * @param inactiveRules       rule types the PDL turned off, e.g. "REST_TIME"; their violations are not reported
 * @param strengths           rule types the PDL set to a strength other than the rule's own (e.g. CAN_ONLY: SOFT)
 * @param templateRules       rules the PDL added from templates (MAX_DAYS_IN_ROW, ...), each with its own strength
 * @param minFreeWeekends     WEEKENDS: at least this many free weekends per care worker and month (default 1, user 2026-11-27)
 * @param minWorkedWeekends   WEEKENDS: at least this many worked weekends per care worker and month (default 1)
 */
public record RuleSettings(double restTimeHours, double maxHoursPerDay, List<Requirement> requirements,
                           boolean azubiCountsAsHelfer, Set<String> inactiveRules, Map<String, Strength> strengths,
                           List<TemplateRule> templateRules, int minFreeWeekends, int minWorkedWeekends) {

    public RuleSettings {
        requirements = List.copyOf(requirements);
        inactiveRules = Set.copyOf(inactiveRules);
        strengths = Map.copyOf(strengths);
        templateRules = List.copyOf(templateRules);
    }

    public static RuleSettings defaults() {
        return new RuleSettings(11, 10, List.of(), true, Set.of(), Map.of(), List.of(), 1, 1);
    }

    public boolean isActive(String ruleType) {
        return !inactiveRules.contains(ruleType);
    }

    /** The strength the PDL chose for a rule type, or the rule's own. */
    public Strength strengthOf(String ruleType, Strength own) {
        return strengths.getOrDefault(ruleType, own);
    }

    public RuleSettings withRestTimeHours(double hours) {
        return new RuleSettings(hours, maxHoursPerDay, requirements, azubiCountsAsHelfer, inactiveRules, strengths, templateRules, minFreeWeekends, minWorkedWeekends);
    }

    public RuleSettings withMaxHoursPerDay(double hours) {
        return new RuleSettings(restTimeHours, hours, requirements, azubiCountsAsHelfer, inactiveRules, strengths, templateRules, minFreeWeekends, minWorkedWeekends);
    }

    public RuleSettings withRequirements(List<Requirement> list) {
        return new RuleSettings(restTimeHours, maxHoursPerDay, list, azubiCountsAsHelfer, inactiveRules, strengths, templateRules, minFreeWeekends, minWorkedWeekends);
    }

    public RuleSettings withAzubiCountsAsHelfer(boolean counts) {
        return new RuleSettings(restTimeHours, maxHoursPerDay, requirements, counts, inactiveRules, strengths, templateRules, minFreeWeekends, minWorkedWeekends);
    }

    public RuleSettings withInactiveRules(Set<String> ruleTypes) {
        return new RuleSettings(restTimeHours, maxHoursPerDay, requirements, azubiCountsAsHelfer, ruleTypes, strengths, templateRules, minFreeWeekends, minWorkedWeekends);
    }

    public RuleSettings withStrengths(Map<String, Strength> byRuleType) {
        return new RuleSettings(restTimeHours, maxHoursPerDay, requirements, azubiCountsAsHelfer, inactiveRules, byRuleType, templateRules, minFreeWeekends, minWorkedWeekends);
    }

    public RuleSettings withTemplateRules(List<TemplateRule> rules) {
        return new RuleSettings(restTimeHours, maxHoursPerDay, requirements, azubiCountsAsHelfer, inactiveRules, strengths, rules, minFreeWeekends, minWorkedWeekends);
    }

    public RuleSettings withWeekends(int minFree, int minWorked) {
        return new RuleSettings(restTimeHours, maxHoursPerDay, requirements, azubiCountsAsHelfer, inactiveRules, strengths,
                templateRules, minFree, minWorked);
    }
}
