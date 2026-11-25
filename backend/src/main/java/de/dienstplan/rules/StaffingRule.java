package de.dienstplan.rules;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Minimum staff and minimum Fachkräfte per shift (both hard), for every day of the plan and every
 * {@link Requirement} of that weekday.
 * <ul>
 *   <li>Only care codes count (not A1, A3, ...), and only codes of the requirement's category.</li>
 *   <li>A night counts on the day it starts.</li>
 *   <li>Each person counts once per shift, even with two entries (e.g. F6 and F1).</li>
 *   <li>Fachkraft and Helfer count for the total; Azubi too if the PDL says so (default yes);
 *       VERWALTUNG, SONSTIGE and a missing group never.</li>
 *   <li>A Fachkraft counts as Fachkraft only on a code the PDL opened for Fachkräfte. On a Helfer code
 *       (allowed groups set, without FACHKRAFT, e.g. N) she counts as Helfer. While "who may work it" is
 *       not set yet, the person's group decides.</li>
 *   <li>A requirement without building counts all buildings together.</li>
 * </ul>
 * One requirement gives at most two violations per day: MIN_STAFF and MIN_FACHKRAFT. A missing
 * Fachkraft gets a hint naming the Fachkräfte who work a Verwaltung code (A1, ...) that day and may
 * work in that building: they do not count, but the PDL may want to move one onto the shift.
 */
final class StaffingRule implements Rule {

    static final String MIN_STAFF = "MIN_STAFF";
    static final String MIN_FACHKRAFT = "MIN_FACHKRAFT";

    @Override
    public List<Violation> check(Plan plan, RuleSettings settings) {
        Map<UUID, String> buildingNames = plan.buildings().stream()
                .collect(Collectors.toMap(Building::id, Building::name));
        List<Violation> violations = new ArrayList<>();
        plan.days().forEach(day -> {
            for (Requirement req : settings.requirements()) {
                if (req.weekday() == day.getDayOfWeek()) {
                    check(plan, settings, day, req, buildingNames, violations);
                }
            }
        });
        return violations;
    }

    private static void check(Plan plan, RuleSettings settings, LocalDate day, Requirement req,
                              Map<UUID, String> buildingNames, List<Violation> violations) {
        // per person: does any of their entries in this shift count as Fachkraft?
        Map<Employee, Boolean> people = new LinkedHashMap<>();
        Map<UUID, Employee> byId = new LinkedHashMap<>();
        for (Assignment a : plan.assignments()) {
            if (a.date().equals(day) && a.code().countsForCare() && a.code().category() == req.category()
                    && inBuilding(req, a.buildingId())) {
                Employee e = byId.computeIfAbsent(a.employee().id(), id -> a.employee());
                people.merge(e, countsAsFachkraft(e, a.code()), Boolean::logicalOr);
            }
        }

        long total = people.keySet().stream().filter(e -> countsForTotal(e, settings)).count();
        long fachkraft = people.values().stream().filter(Boolean::booleanValue).count();

        String shift = "%s, %s %s".formatted(GermanText.day(day), req.category().label,
                req.buildingId() == null ? "alle Häuser" : buildingNames.getOrDefault(req.buildingId(), "?"));
        if (total < req.minTotal()) {
            violations.add(new Violation(MIN_STAFF, Strength.HARD, day, null, req.buildingId(),
                    "%s: %d %s, mindestens %d".formatted(shift, total, total == 1 ? "Person" : "Personen",
                            req.minTotal())));
        }
        if (fachkraft < req.minFachkraft()) {
            violations.add(new Violation(MIN_FACHKRAFT, Strength.HARD, day, null, req.buildingId(),
                    "%s: %s, mindestens %d".formatted(shift,
                            fachkraft == 0 ? "keine Fachkraft" : fachkraft + (fachkraft == 1 ? " Fachkraft" : " Fachkräfte"),
                            req.minFachkraft()),
                    fachkraftInVerwaltungHint(plan, day, req)));
        }
    }

    private static boolean inBuilding(Requirement req, UUID buildingId) {
        return req.buildingId() == null || req.buildingId().equals(buildingId);
    }

    /** Fachkraft on a code open to Fachkräfte (or not set up yet). On a Helfer code she counts as Helfer. */
    private static boolean countsAsFachkraft(Employee e, ShiftCode code) {
        return e.qualification() == QualificationGroup.FACHKRAFT
                && (code.allowed() == null || code.allowed().contains(QualificationGroup.FACHKRAFT));
    }

    private static boolean countsForTotal(Employee e, RuleSettings settings) {
        QualificationGroup group = e.qualification();
        if (group == null) {
            return false;
        }
        return switch (group) {
            case FACHKRAFT, HELFER -> true;
            case AZUBI -> settings.azubiCountsAsHelfer();
            case VERWALTUNG, SONSTIGE -> false;
        };
    }

    /** "Fachkraft in Verwaltung heute: Anna Test (A1). Als Fachkraft für diesen Dienst einsetzen?" or null. */
    private static String fachkraftInVerwaltungHint(Plan plan, LocalDate day, Requirement req) {
        List<String> names = plan.assignments().stream()
                .filter(a -> a.date().equals(day) && a.code().category() == Category.VERWALTUNG)
                .filter(a -> a.employee().qualification() == QualificationGroup.FACHKRAFT)
                .filter(a -> req.buildingId() == null || a.employee().buildings().contains(req.buildingId()))
                .map(a -> "%s (%s)".formatted(a.employee().name(), a.code().code()))
                .distinct()
                .toList();
        if (names.isEmpty()) {
            return null;
        }
        return "Fachkraft in Verwaltung heute: %s. Als Fachkraft für diesen Dienst einsetzen?"
                .formatted(String.join(", ", names));
    }
}
