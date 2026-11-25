package de.dienstplan.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * "Who may work it" (hard): every entry must fit the groups the PDL allowed for its code.
 * <ul>
 *   <li>A Fachkraft may also work a code open to Helfer (fills a Helfer place), not the reverse.</li>
 *   <li>An Azubi may also work a code open to Helfer (Azubi = Helfer, user decision 2026-11-25).</li>
 *   <li>Codes without "who may work it" (not set yet, or ABWESEND / MARKER) are not checked.</li>
 *   <li>A person without group working a care code gets GROUP_MISSING: they count for nothing until
 *       the PDL sets the group, so the PDL must know why.</li>
 * </ul>
 * One violation per person, day and code.
 */
final class AllowedGroupRule implements Rule {

    static final String TYPE = "ALLOWED_GROUP";
    static final String GROUP_MISSING = "GROUP_MISSING";

    @Override
    public List<Violation> check(Plan plan, RuleSettings settings) {
        List<Violation> violations = new ArrayList<>();
        plan.assignments().stream().distinct().forEach(a -> {
            Employee e = a.employee();
            ShiftCode code = a.code();
            if (e.qualification() == null) {
                if (code.countsForCare()) {
                    violations.add(new Violation(GROUP_MISSING, Strength.HARD, a.date(), e.id(), a.buildingId(),
                            "%s: Gruppe fehlt – zählt nicht für %s am %s".formatted(e.name(), code.code(),
                                    GermanText.day(a.date())),
                            "Bitte Gruppe festlegen (Fachkraft, Helfer, Azubi, ...)."));
                }
                return;
            }
            if (code.allowed() == null || mayWork(e.qualification(), code.allowed())) {
                return;
            }
            violations.add(new Violation(TYPE, Strength.HARD, a.date(), e.id(), a.buildingId(),
                    "%s (%s): %s am %s ist nur für %s".formatted(e.name(), label(e.qualification()), code.code(),
                            GermanText.day(a.date()), labels(code.allowed()))));
        });
        return violations;
    }

    static boolean mayWork(QualificationGroup group, Set<QualificationGroup> allowed) {
        if (allowed.contains(group)) {
            return true;
        }
        return switch (group) {
            case FACHKRAFT, AZUBI -> allowed.contains(QualificationGroup.HELFER);
            case HELFER, VERWALTUNG, SONSTIGE -> false;
        };
    }

    private static String labels(Set<QualificationGroup> groups) {
        return groups.stream().sorted().map(AllowedGroupRule::label).collect(Collectors.joining(", "));
    }

    private static String label(QualificationGroup group) {
        return switch (group) {
            case FACHKRAFT -> "Fachkraft";
            case HELFER -> "Helfer";
            case AZUBI -> "Azubi";
            case VERWALTUNG -> "Verwaltung";
            case SONSTIGE -> "Sonstige";
        };
    }
}
