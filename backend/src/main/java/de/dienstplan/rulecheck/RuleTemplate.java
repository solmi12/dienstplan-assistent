package de.dienstplan.rulecheck;

import de.dienstplan.rules.Strength;

/**
 * The templates the PDL can add rules from, as often as she wants (user decision 2026-11-26).
 * Suggested numbers only where the project plan gives them (6 days, 4 nights, 2 weekends, soft);
 * everything else, and every weight, is set by the PDL.
 */
enum RuleTemplate {

    MAX_DAYS_IN_ROW("Max. Tage am Stück", Param.COUNT, "Tage", 1, 6, Strength.SOFT),
    MAX_NIGHTS_IN_ROW("Max. Nächte am Stück", Param.COUNT, "Nächte", 1, 4, Strength.SOFT),
    MAX_WEEKENDS_PER_MONTH("Max. Samstage und Sonntage im Monat (je einzeln)", Param.COUNT, "Samstage / Sonntage", 0, 2, Strength.SOFT),
    NEVER_ON_WEEKDAYS("Nie an Wochentagen", Param.WEEKDAYS, null, 0, null, null),
    NOT_NEXT_DAY("Nach Dienst X nicht Dienst Y am nächsten Tag", Param.SHIFTS, null, 0, null, null),
    FREE_DAYS_AFTER_NIGHTS("Freie Tage nach Nachtdiensten", Param.COUNT, "Tage", 1, null, null);

    /** What the PDL fills in: a number, weekdays, or two shifts (after / next). */
    enum Param { COUNT, WEEKDAYS, SHIFTS }

    final String label;
    final Param param;
    /** Unit of the number, e.g. "Tage"; null if the template has no number. */
    final String countLabel;
    final int minCount;
    final Integer suggestedCount;
    final Strength suggestedStrength;

    RuleTemplate(String label, Param param, String countLabel, int minCount, Integer suggestedCount,
                 Strength suggestedStrength) {
        this.label = label;
        this.param = param;
        this.countLabel = countLabel;
        this.minCount = minCount;
        this.suggestedCount = suggestedCount;
        this.suggestedStrength = suggestedStrength;
    }
}
