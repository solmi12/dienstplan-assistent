package de.dienstplan.rules;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * One legend entry as the rules see it. Hours are taken from the legend, never recalculated.
 *
 * @param times         one range, two for split shifts (GD 06:45-10:45 | 15:00-20:45), or none
 * @param hours         paid hours as written; null = the legend shows no hours (X, WF, UR, FW, ...)
 * @param countsForCare counts towards a shift's staffing (administration codes do not)
 * @param allowed       who may work it; null = not set yet ("to be set by PDL")
 * @param locked        fixed entry (Urlaub, Schule, Fortbildung)
 * @param blocksDay     "Ganzer Tag – kein Dienst daneben" (Urlaub, Krank, Schule; not FW), set by the PDL
 */
public record ShiftCode(String code, String label, Category category, List<TimeRange> times, BigDecimal hours,
                        boolean countsForCare, Set<QualificationGroup> allowed, boolean locked, boolean blocksDay) {

    public ShiftCode {
        times = List.copyOf(times);
        allowed = allowed == null ? null : Set.copyOf(allowed);
    }

    /**
     * Working time = a code with times AND paid hours. Day entries like X or WF (12:00-12:00) or
     * UR (08:00-08:00) have times in the legend but no hours, so they are not working time.
     */
    public boolean isWorkingTime() {
        return !times.isEmpty() && hours != null;
    }

    /** Start of the first range on the given day. */
    public LocalDateTime startOn(LocalDate day) {
        return day.atTime(times.getFirst().start());
    }

    /** End of the last range. A range that ends at or before its start (night) ends the next day. */
    public LocalDateTime endOn(LocalDate day) {
        LocalDateTime cursor = startOn(day);
        LocalDateTime end = cursor;
        for (TimeRange range : times) {
            LocalDateTime start = cursor.toLocalDate().atTime(range.start());
            if (start.isBefore(cursor)) {
                start = start.plusDays(1);
            }
            end = start.toLocalDate().atTime(range.end());
            if (!end.isAfter(start)) {
                end = end.plusDays(1);
            }
            cursor = end;
        }
        return end;
    }
}
