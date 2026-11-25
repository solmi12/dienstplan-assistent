package de.dienstplan.rules;

/**
 * What a person counts as for the rules (database column employee.staff_group, Flyway V5).
 * The PDL picks one group per person; the free-text title ("Krankenschwester", ...) is never read by the rules.
 * Azubis count as Helfer or not at all, as the PDL decides (RuleSettings).
 */
public enum QualificationGroup {
    FACHKRAFT, HELFER, AZUBI,
    /** Administration. */
    VERWALTUNG,
    /** Other; never counted for care shifts. */
    SONSTIGE
}
