/**
 * Plan generation (M6): fills the places a month still needs (minimum staffing) with the Timefold Solver.
 * Existing entries are fixed and never changed. The hard rules are the real rule check (pure {@code rules}
 * module); {@link de.dienstplan.planner.PlanGenerator} is pure (no database, no web), the service around
 * it loads the month and saves the result as a SUGGESTION.
 */
package de.dienstplan.planner;
