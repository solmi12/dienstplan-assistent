package de.dienstplan.rules;

import java.util.ArrayList;
import java.util.List;

/**
 * "Kann nur" (hard): a person with a {@link CanOnly} limit works only those shifts.
 * Only care codes of Früh / Spät / Nacht / Geteilt are checked (Verwaltung, Schule, absences are not).
 * <ul>
 *   <li>Confirmed by the PDL: a plain violation, "kann nur Früh".</li>
 *   <li>Only learned from the import: the same violation, phrased as a question with a hint
 *       "Bitte bestätigen", because the PDL always decides whether the person can do it.</li>
 * </ul>
 */
final class CanOnlyRule implements Rule {

    static final String TYPE = "CAN_ONLY";

    @Override
    public List<Violation> check(Plan plan, RuleSettings settings) {
        List<Violation> violations = new ArrayList<>();
        plan.assignments().stream().distinct().forEach(a -> {
            Employee e = a.employee();
            CanOnly limit = e.canOnly();
            Category shift = a.code().category();
            if (limit == null || !a.code().countsForCare() || !CanOnly.SHIFTS.contains(shift)
                    || limit.shifts().contains(shift)) {
                return;
            }
            String day = GermanText.day(a.date());
            if (limit.confirmed()) {
                violations.add(new Violation(TYPE, Strength.HARD, a.date(), e.id(), a.buildingId(),
                        "%s: %s (%s) am %s, kann nur %s".formatted(e.name(), shift.label, a.code().code(), day,
                                limit.label())));
            } else {
                violations.add(new Violation(TYPE, Strength.HARD, a.date(), e.id(), a.buildingId(),
                        "%s arbeitet sonst nur %s – %s (%s) am %s?".formatted(e.name(), limit.label(), shift.label,
                                a.code().code(), day),
                        "Bitte bestätigen: Kann %s auch %s?".formatted(e.name(), shift.label)));
            }
        });
        return violations;
    }
}
