package de.dienstplan.rules;

/**
 * The numbers the PDL sets for the rule catalogue ("rules are data, not code").
 * Defaults follow the project plan; ArbZG values are the legal limits.
 *
 * @param restTimeHours  minimum rest between two shifts (ArbZG: 11)
 * @param maxHoursPerDay maximum paid hours on one day (ArbZG: 10)
 */
public record RuleSettings(double restTimeHours, double maxHoursPerDay) {

    public static RuleSettings defaults() {
        return new RuleSettings(11, 10);
    }

    public RuleSettings withRestTimeHours(double hours) {
        return new RuleSettings(hours, maxHoursPerDay);
    }

    public RuleSettings withMaxHoursPerDay(double hours) {
        return new RuleSettings(restTimeHours, hours);
    }
}
