package de.dienstplan.rulecheck;

/**
 * The PDL's setting PREFERENCE_LEARNING as valid on a day, for the import.
 *
 * @param active       false = learn nothing
 * @param onlyPercent  "kann nur" from this share of the care shifts (default 80, user 2026-11-27; was 90)
 * @param likesPercent "lieber" from this share (default 70)
 * @param minShifts    at least this many care shifts before any suggestion; null = not set (no minimum)
 */
public record LearningSettings(boolean active, int onlyPercent, int likesPercent, Integer minShifts) {
}
