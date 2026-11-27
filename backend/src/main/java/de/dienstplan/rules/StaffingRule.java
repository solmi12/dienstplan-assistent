package de.dienstplan.rules;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Staffing per station and shift, every day of the plan (user decision 2026-11-26).
 * <ul>
 *   <li>MIN_FACHKRAFT (hard): fewer Fachkräfte than the minimum.</li>
 *   <li>MIN_STAFF (hard): fewer Helfer places filled than the minimum. Fachkräfte above the Fachkraft
 *       number fill Helfer places (a Fachkraft may fill a Helfer place, not the reverse).</li>
 *   <li>IDEAL_STAFF (soft): minimum kept, but below the "better" numbers.</li>
 * </ul>
 * Counting: see {@link StaffCount}. A requirement without station counts all stations together.
 * A missing Fachkraft gets a hint naming the Fachkräfte who work a Verwaltung code (A1, ...) that day
 * and may work on that station: they do not count, but the PDL may want to move one onto the shift.
 */
final class StaffingRule implements Rule {

    static final String MIN_STAFF = "MIN_STAFF";
    static final String MIN_FACHKRAFT = "MIN_FACHKRAFT";
    static final String IDEAL_STAFF = "IDEAL_STAFF";

    @Override
    public List<Violation> check(Plan plan, RuleSettings settings) {
        Map<UUID, String> names = plan.buildings().stream().collect(Collectors.toMap(Building::id, Building::name));
        List<Violation> violations = new ArrayList<>();
        plan.days().forEach(day -> {
            for (Requirement req : settings.requirements()) {
                check(plan, settings, day, req, names, violations);
            }
        });
        return violations;
    }

    private static void check(Plan plan, RuleSettings settings, LocalDate day, Requirement req,
                              Map<UUID, String> names, List<Violation> violations) {
        StaffCount count = StaffCount.of(plan.assignments(), day, req.category(), req.buildingId(),
                settings.azubiCountsAsHelfer());
        int fachkraft = count.fachkraft();
        int helfer = count.helfer();

        String shift = "%s, %s %s".formatted(GermanText.day(day), req.category().label,
                req.buildingId() == null ? "alle Stationen" : names.getOrDefault(req.buildingId(), "?"));
        boolean belowMinimum = false;
        if (fachkraft < req.minFachkraft()) {
            belowMinimum = true;
            violations.add(new Violation(MIN_FACHKRAFT, Strength.HARD, day, null, req.buildingId(),
                    "%s: %s, mindestens %d".formatted(shift, fachkraefte(fachkraft), req.minFachkraft()),
                    fachkraftInVerwaltungHint(plan, day, req)));
        }
        int helferPlaces = helfer + Math.max(0, fachkraft - req.minFachkraft());
        if (helferPlaces < req.minHelfer()) {
            belowMinimum = true;
            violations.add(new Violation(MIN_STAFF, Strength.HARD, day, null, req.buildingId(),
                    "%s: %d Helfer, mindestens %d".formatted(shift, helferPlaces, req.minHelfer())));
        }
        if (!belowMinimum && req.hasIdeal()) {
            int idealFk = req.idealFachkraftOrMin();
            int idealHelfer = req.idealHelferOrMin();
            int helferForIdeal = helfer + Math.max(0, fachkraft - idealFk);
            if (fachkraft < idealFk || helferForIdeal < idealHelfer) {
                violations.add(new Violation(IDEAL_STAFF, Strength.SOFT, day, null, req.buildingId(),
                        "%s: %s und %d Helfer, besser %s und %d Helfer".formatted(shift,
                                fachkraefte(Math.min(fachkraft, idealFk)), helferForIdeal,
                                fachkraefte(idealFk), idealHelfer)));
            }
        }
    }

    /** "keine Fachkraft", "1 Fachkraft", "2 Fachkräfte". */
    private static String fachkraefte(int n) {
        return n == 0 ? "keine Fachkraft" : n + (n == 1 ? " Fachkraft" : " Fachkräfte");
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
