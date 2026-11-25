/**
 * The rule check over REST: reads employees, shift codes, rule settings and staffing of the current
 * home from the database, maps them into the pure {@code rules} module and returns the violations.
 * All database and web code for the rule check lives here, so {@code rules} stays pure.
 */
package de.dienstplan.rulecheck;
