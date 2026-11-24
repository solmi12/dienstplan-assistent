package de.dienstplan.devdata;

import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;

/** Minimum staffing for one shift category in one or more buildings (night: both together). */
record Requirement(ShiftCategory category, Set<Building> buildings, int weekdayMin, int weekendMin,
                   int minFachkraft) {

    int minTotal(LocalDate day) {
        return FakePlan.isWeekend(day) ? weekendMin : weekdayMin;
    }

    /** e.g. "Früh Altbau" or "Nacht Altbau+Neubau". */
    String label() {
        return category.label + " " + buildings.stream().map(b -> b.label).collect(Collectors.joining("+"));
    }
}
