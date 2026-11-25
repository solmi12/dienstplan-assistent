package de.dienstplan.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A person works only in the buildings they may work in (hard, user decision 2026-11-25):
 * {@link Employee#buildings()} = home building plus the buildings the PDL added.
 * <ul>
 *   <li>Entries without building (Urlaub, Frei, ...) are not checked.</li>
 *   <li>A person with no building at all is not checked (nothing set yet, never guessed).</li>
 * </ul>
 * The soft "stay in home building" is a different rule (planner, M6).
 */
final class AllowedBuildingRule implements Rule {

    static final String TYPE = "ALLOWED_BUILDING";

    @Override
    public List<Violation> check(Plan plan, RuleSettings settings) {
        Map<UUID, String> names = plan.buildings().stream().collect(Collectors.toMap(Building::id, Building::name));
        List<Violation> violations = new ArrayList<>();
        plan.assignments().stream().distinct().forEach(a -> {
            Employee e = a.employee();
            if (a.buildingId() == null || e.buildings().isEmpty() || e.buildings().contains(a.buildingId())) {
                return;
            }
            String allowed = e.buildings().stream().map(id -> names.getOrDefault(id, "?")).sorted()
                    .collect(Collectors.joining(" und "));
            violations.add(new Violation(TYPE, Strength.HARD, a.date(), e.id(), a.buildingId(),
                    "%s: %s im %s am %s, darf nur im %s arbeiten".formatted(e.name(), a.code().code(),
                            names.getOrDefault(a.buildingId(), "?"), GermanText.day(a.date()), allowed)));
        });
        return violations;
    }
}
