package de.dienstplan.devdata;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * One line of the plan legend. Hours are taken as written, never recalculated.
 *
 * @param hours          paid hours; {@code null} means "the worker's daily target" (Urlaub)
 * @param countsForCare  counts towards a shift's staffing (administration codes do not)
 * @param fachkraftOnly  only a Fachkraft may work it (NFK)
 * @param fixedEntry     locked entry the planner may never change (Urlaub, Schule, Fortbildung)
 */
record ShiftCode(String code, String label, ShiftCategory category, LocalTime start, LocalTime end,
                 int breakMinutes, Double hours, boolean countsForCare, boolean fachkraftOnly,
                 boolean fixedEntry) {

    boolean hasTimes() {
        return start != null;
    }

    double paidHours(Worker worker) {
        return hours != null ? hours : worker.dailyTargetHours();
    }

    LocalDateTime startOn(LocalDate day) {
        return day.atTime(start);
    }

    /** Night shifts end on the next morning. */
    LocalDateTime endOn(LocalDate day) {
        return end.isAfter(start) ? day.atTime(end) : day.plusDays(1).atTime(end);
    }
}
