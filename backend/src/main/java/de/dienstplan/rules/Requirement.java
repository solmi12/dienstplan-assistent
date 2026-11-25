package de.dienstplan.rules;

import java.util.Set;
import java.util.UUID;

/**
 * Staffing of one shift on one station, set by the PDL (table requirement). Same numbers every day
 * (user decision 2026-11-26).
 *
 * @param buildingId     the station, or null = all stations together (e.g. one night for both)
 * @param category       FRUEH, SPAET, NACHT or GETEILT
 * @param minFachkraft   at least this many Fachkräfte (hard)
 * @param minHelfer      at least this many Helfer places (hard); a Fachkraft may fill one
 * @param idealFachkraft "better" number of Fachkräfte (soft), or null = same as the minimum
 * @param idealHelfer    "better" number of Helfer (soft), or null = same as the minimum
 */
public record Requirement(UUID buildingId, Category category, int minFachkraft, int minHelfer,
                          Integer idealFachkraft, Integer idealHelfer) {

    private static final Set<Category> SHIFTS = Set.of(Category.FRUEH, Category.SPAET, Category.NACHT, Category.GETEILT);

    public Requirement {
        if (category == null || !SHIFTS.contains(category)) {
            throw new IllegalArgumentException("Staffing is only set for Früh, Spät, Nacht or Geteilt, not " + category);
        }
        if (minFachkraft < 0 || minHelfer < 0) {
            throw new IllegalArgumentException("Minimum must be 0 or more: " + minFachkraft + " / " + minHelfer);
        }
        if (idealFachkraft != null && idealFachkraft < minFachkraft || idealHelfer != null && idealHelfer < minHelfer) {
            throw new IllegalArgumentException("'Better' must not be below the minimum");
        }
    }

    /** Only minimum numbers, no "better". */
    public Requirement(UUID buildingId, Category category, int minFachkraft, int minHelfer) {
        this(buildingId, category, minFachkraft, minHelfer, null, null);
    }

    /** True if the PDL set a "better" number above the minimum. */
    boolean hasIdeal() {
        return idealFachkraftOrMin() > minFachkraft || idealHelferOrMin() > minHelfer;
    }

    public int idealFachkraftOrMin() {
        return idealFachkraft != null ? idealFachkraft : minFachkraft;
    }

    public int idealHelferOrMin() {
        return idealHelfer != null ? idealHelfer : minHelfer;
    }
}
