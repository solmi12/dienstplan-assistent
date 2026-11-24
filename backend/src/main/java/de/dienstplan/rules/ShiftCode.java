package de.dienstplan.rules;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Set;

/**
 * One legend entry as the rules see it. Hours are taken from the legend, never recalculated.
 *
 * @param hours         paid hours; null = the worker's daily target (Urlaub), not working time
 * @param countsForCare counts towards a shift's staffing (A1, AD, QB ... do not)
 * @param allowed       who may work it
 * @param locked        fixed entry (Urlaub, Schule, Fortbildung)
 */
public record ShiftCode(String code, String label, Category category, LocalTime start, LocalTime end,
                        BigDecimal hours, boolean countsForCare, Set<QualificationGroup> allowed, boolean locked) {

    public ShiftCode {
        if ((start == null) != (end == null)) {
            throw new IllegalArgumentException(code + ": start and end must both be set or both be empty");
        }
        allowed = Set.copyOf(allowed);
    }

    /** A code with times is working time (shifts, administration, school); UR, X, WF have none. */
    public boolean hasTimes() {
        return start != null;
    }

    public LocalDateTime startOn(LocalDate day) {
        return day.atTime(start);
    }

    /** Shifts that end at or before their start time (nights) end on the next day. */
    public LocalDateTime endOn(LocalDate day) {
        return end.isAfter(start) ? day.atTime(end) : day.plusDays(1).atTime(end);
    }
}
