package de.dienstplan.rulecheck;

import java.util.UUID;

/**
 * One staffing line set by the PDL: at least {@code minTotal} people, of them {@code minFachkraft}
 * Fachkräfte, for this shift on this weekday.
 *
 * @param buildingId the building, or null = all buildings together (e.g. one night rule for both)
 * @param weekday    1 = Monday ... 7 = Sunday (ISO)
 * @param category   FRUEH, SPAET, NACHT or GETEILT
 */
record StaffingDto(UUID id, UUID buildingId, int weekday, StaffingShift category, int minTotal, int minFachkraft) {

    /** The shifts staffing is set for. */
    enum StaffingShift { FRUEH, SPAET, NACHT, GETEILT }
}
