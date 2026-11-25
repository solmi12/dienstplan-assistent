package de.dienstplan.rules;

import java.time.DayOfWeek;
import java.util.Set;
import java.util.UUID;

/**
 * Minimum staffing for one shift, set by the PDL (database table requirement).
 *
 * @param buildingId   the building, or null = all buildings together (e.g. one night rule for both)
 * @param weekday      the day of the week it applies to
 * @param category     FRUEH, SPAET, NACHT or GETEILT
 * @param minTotal     minimum number of people (Fachkraft + Helfer)
 * @param minFachkraft minimum number of Fachkräfte among them
 */
public record Requirement(UUID buildingId, DayOfWeek weekday, Category category, int minTotal, int minFachkraft) {

    private static final Set<Category> SHIFTS = Set.of(Category.FRUEH, Category.SPAET, Category.NACHT, Category.GETEILT);

    public Requirement {
        if (weekday == null || category == null) {
            throw new IllegalArgumentException("A requirement needs a weekday and a category");
        }
        if (!SHIFTS.contains(category)) {
            throw new IllegalArgumentException("Staffing is only set for Früh, Spät, Nacht or Geteilt, not " + category);
        }
        if (minTotal < 0 || minFachkraft < 0 || minFachkraft > minTotal) {
            throw new IllegalArgumentException("Need 0 <= minFachkraft <= minTotal, got " + minFachkraft + " / " + minTotal);
        }
    }
}
