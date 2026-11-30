package de.dienstplan.rulecheck;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Result of a rule check. No violations = the plan keeps every active rule.
 *
 * @param hardCount  number of HARD violations (a plan with any is never suggested)
 * @param softCount  number of SOFT violations
 * @param violations sorted by date, then rule type
 */
public record RuleCheckResponse(int hardCount, int softCount, List<ViolationDto> violations) {

    /**
     * One broken rule.
     *
     * @param rule       rule type, e.g. REST_TIME, MIN_STAFF, MIN_FACHKRAFT, ALLOWED_GROUP, GROUP_MISSING,
     *                   CAN_ONLY, MAX_HOURS_PER_DAY, ACTIVE_DATES
     * @param strength   HARD or SOFT
     * @param employeeId the person concerned, or null (a whole shift)
     * @param buildingId the building concerned, or null
     * @param message    German text for the PDL
     * @param hint       a question or suggestion for the PDL, or null
     *                   (e.g. "Bitte bestätigen: Kann Lena Test auch Spät?")
     */
    public record ViolationDto(String rule, String strength, LocalDate date, UUID employeeId, UUID buildingId,
                        String message, String hint) {
    }
}
