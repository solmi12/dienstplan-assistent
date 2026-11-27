package de.dienstplan.rulecheck;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import de.dienstplan.rules.Building;
import de.dienstplan.rules.Employee;
import de.dienstplan.rules.RuleSettings;
import de.dienstplan.rules.ShiftCode;

/**
 * Everything the rules need about the current home, as valid on one day (the plan start), for other
 * modules that run the {@link de.dienstplan.rules.RuleChecker} themselves (e.g. Ersatz finden).
 *
 * @param employees every employee (inactive ones too), by id
 * @param codes     every version of every shift code, by id
 * @param settings  rule settings, staffing and template rules valid on that day
 * @param weights   the PDL's weights for soft rules
 */
public record HomeRules(List<Building> buildings, Map<UUID, Employee> employees, Map<UUID, ShiftCode> codes,
                        RuleSettings settings, RuleWeights weights) {

    public HomeRules {
        buildings = List.copyOf(buildings);
        employees = Map.copyOf(employees);
        codes = Map.copyOf(codes);
    }
}
