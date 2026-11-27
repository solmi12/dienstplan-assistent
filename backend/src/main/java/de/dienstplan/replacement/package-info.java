/**
 * Ersatz finden (M4): when someone is absent, who can take their shifts? Reads the saved month plan,
 * tries every active employee with the real rule check ({@link de.dienstplan.replacement.ReplacementFinder},
 * pure) and returns a ranked list with reasons, plus who is excluded and why. Saves nothing.
 */
package de.dienstplan.replacement;
