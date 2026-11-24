package de.dienstplan.rules;

import java.util.List;

/** One rule type of the catalogue. Implementations are pure functions of plan and settings. */
interface Rule {

    List<Violation> check(Plan plan, RuleSettings settings);
}
