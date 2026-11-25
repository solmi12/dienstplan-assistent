package de.dienstplan.rules;

import java.time.LocalDate;
import java.util.UUID;

/**
 * One broken rule, with a German message for the PDL.
 *
 * @param rule       rule type from the catalogue, e.g. REST_TIME
 * @param employeeId the person concerned, or null (e.g. a whole shift is understaffed)
 * @param buildingId the building concerned, or null
 * @param hint       a suggestion for the PDL, or null. Only a question: the PDL decides, the rules never
 *                   change the plan (e.g. "Fachkraft in Verwaltung heute: ... Als Fachkraft einsetzen?")
 */
public record Violation(String rule, Strength strength, LocalDate date, UUID employeeId, UUID buildingId,
                        String message, String hint) {

    /** A violation without a hint. */
    public Violation(String rule, Strength strength, LocalDate date, UUID employeeId, UUID buildingId,
                     String message) {
        this(rule, strength, date, employeeId, buildingId, message, null);
    }
}
