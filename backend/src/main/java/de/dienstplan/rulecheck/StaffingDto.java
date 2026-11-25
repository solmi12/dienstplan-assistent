package de.dienstplan.rulecheck;

import java.util.UUID;

/**
 * Staffing of one shift on one station, set by the PDL. Same numbers every day.
 *
 * @param buildingId     the station, or null = all stations together (e.g. one night for both)
 * @param category       FRUEH, SPAET, NACHT or GETEILT
 * @param minFachkraft   at least this many Fachkräfte (hard)
 * @param minHelfer      at least this many Helfer (hard); an extra Fachkraft may fill a Helfer place
 * @param idealFachkraft "better" number of Fachkräfte (soft), or null = not set
 * @param idealHelfer    "better" number of Helfer (soft), or null = not set
 */
record StaffingDto(UUID id, UUID buildingId, StaffingShift category, int minFachkraft, int minHelfer,
                   Integer idealFachkraft, Integer idealHelfer) {

    /** The shifts staffing is set for. */
    enum StaffingShift { FRUEH, SPAET, NACHT, GETEILT }
}
