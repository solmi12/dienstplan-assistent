package de.dienstplan.devdata;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * One row of the real legend (docs/shift-codes.csv), as the generator uses it. The *Text fields keep
 * the CSV values exactly as written (for the Excel legend); hours are never recalculated.
 *
 * @param start         first start time, or null for split shifts (GD) which the generator never plans
 * @param hours         paid hours as written; null = no hours in the legend (X, WF, UR, FW, ...)
 * @param countsForCare counts towards a shift's staffing
 * @param fixedEntry    locked entry the planner may never change (project plan: Urlaub, Schule, FW)
 */
record ShiftCode(String code, String label, ShiftCategory category, LocalTime start, LocalTime end,
                 String startText, String endText, String breakText, Double hours, String hoursText,
                 boolean countsForCare, boolean fixedEntry) {

    /** Working time = a code with times AND paid hours. Day entries like X (12:00-12:00) are not. */
    boolean isWorkingTime() {
        return start != null && hours != null;
    }

    /** Hours as written in the legend; codes without hours count 0 (e.g. Urlaub: credit not in the CSV). */
    double paidHours() {
        return hours != null ? hours : 0.0;
    }

    LocalDateTime startOn(LocalDate day) {
        return day.atTime(start);
    }

    /** Night shifts end on the next morning. */
    LocalDateTime endOn(LocalDate day) {
        return end.isAfter(start) ? day.atTime(end) : day.plusDays(1).atTime(end);
    }
}
