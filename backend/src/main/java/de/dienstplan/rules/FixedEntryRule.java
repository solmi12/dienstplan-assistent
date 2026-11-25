package de.dienstplan.rules;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Fixed entries (hard): a person with a "ganzer Tag" entry (Urlaub, Krank, Schule; code setting
 * blocksDay, set by the PDL) gets no other shift that day (user decision 2026-11-25).
 * <ul>
 *   <li>"Other shift" = an entry with working time (F6, A1, ...) or another "ganzer Tag" entry
 *       (e.g. UR and SAF on the same day).</li>
 *   <li>Markers (X, WF, Besprechung) and entries like FW (not "ganzer Tag", no working time) are fine.</li>
 * </ul>
 * One violation per person, day and "ganzer Tag" code, naming all other entries.
 * That a planner must not change a fixed cell is checked later against the stored plan (M5/M6).
 */
final class FixedEntryRule implements Rule {

    static final String TYPE = "FIXED_ENTRY";

    @Override
    public List<Violation> check(Plan plan, RuleSettings settings) {
        List<Violation> violations = new ArrayList<>();
        for (Employee employee : plan.employees()) {
            Map<LocalDate, List<Assignment>> byDay = new TreeMap<>();
            for (Assignment a : plan.assignmentsOf(employee)) {
                byDay.computeIfAbsent(a.date(), d -> new ArrayList<>()).add(a);
            }
            byDay.forEach((day, entries) -> {
                List<String> wholeDay = entries.stream().filter(a -> a.code().blocksDay())
                        .map(a -> a.code().code()).distinct().toList();
                for (String fixed : wholeDay) {
                    List<Assignment> others = entries.stream()
                            .filter(a -> !a.code().code().equals(fixed))
                            .filter(a -> a.code().isWorkingTime() || a.code().blocksDay())
                            .toList();
                    if (!others.isEmpty()) {
                        Assignment first = others.getFirst();
                        violations.add(new Violation(TYPE, Strength.HARD, day, employee.id(), first.buildingId(),
                                "%s: %s am %s ist ein ganzer Tag, aber auch %s eingetragen".formatted(employee.name(),
                                        fixed, GermanText.day(day),
                                        others.stream().map(a -> a.code().code()).distinct()
                                                .collect(Collectors.joining(", ")))));
                    }
                }
            });
        }
        return violations;
    }
}
