package de.dienstplan.rules;

import java.time.LocalDate;
import java.util.UUID;

/**
 * One broken rule, with a German message for the PDL.
 *
 * @param rule       rule type from the catalogue, e.g. REST_TIME
 * @param employeeId the person concerned, or null (e.g. a whole shift is understaffed)
 * @param buildingId the building concerned, or null
 */
public record Violation(String rule, Strength strength, LocalDate date, UUID employeeId, UUID buildingId,
                        String message) {
}
