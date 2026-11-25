package de.dienstplan.rules;

import java.util.List;

/**
 * The numbers the PDL sets for the rule catalogue ("rules are data, not code").
 * Defaults follow the project plan; ArbZG values are the legal limits.
 *
 * @param restTimeHours       minimum rest between two shifts (ArbZG: 11)
 * @param maxHoursPerDay      maximum paid hours on one day (ArbZG: 10)
 * @param requirements        minimum staffing per building, weekday and shift; none by default
 *                            (the PDL sets them, never guessed)
 * @param azubiCountsAsHelfer whether an Azubi counts as Helfer for staffing (PDL decides). Default true
 *                            (user decision 2026-11-25). An Azubi never counts as Fachkraft
 */
public record RuleSettings(double restTimeHours, double maxHoursPerDay, List<Requirement> requirements,
                           boolean azubiCountsAsHelfer) {

    public RuleSettings {
        requirements = List.copyOf(requirements);
    }

    public static RuleSettings defaults() {
        return new RuleSettings(11, 10, List.of(), true);
    }

    public RuleSettings withRestTimeHours(double hours) {
        return new RuleSettings(hours, maxHoursPerDay, requirements, azubiCountsAsHelfer);
    }

    public RuleSettings withMaxHoursPerDay(double hours) {
        return new RuleSettings(restTimeHours, hours, requirements, azubiCountsAsHelfer);
    }

    public RuleSettings withRequirements(List<Requirement> list) {
        return new RuleSettings(restTimeHours, maxHoursPerDay, list, azubiCountsAsHelfer);
    }

    public RuleSettings withAzubiCountsAsHelfer(boolean counts) {
        return new RuleSettings(restTimeHours, maxHoursPerDay, requirements, counts);
    }
}
