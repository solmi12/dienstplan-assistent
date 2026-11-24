/**
 * The rule check: pure Java, no database, no web, no Spring. Give it a {@link de.dienstplan.rules.Plan}
 * and {@link de.dienstplan.rules.RuleSettings}, get back every broken rule as a
 * {@link de.dienstplan.rules.Violation}. Other modules map their data into this model.
 * Every rule has its own unit tests (RulesArePureTest guards the "no framework" requirement).
 */
package de.dienstplan.rules;
