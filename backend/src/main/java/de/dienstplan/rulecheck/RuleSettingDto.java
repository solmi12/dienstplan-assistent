package de.dienstplan.rulecheck;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One entry of the rule catalogue as it applies on a day.
 *
 * @param type      e.g. REST_TIME
 * @param label     German name for the settings page
 * @param kind      RULE (reports violations) or SWITCH (only on/off, e.g. AZUBI_COUNTS_AS_HELFER)
 * @param active    on or off (for a SWITCH: the switch itself)
 * @param strength  HARD or SOFT; null for a SWITCH
 * @param weight    1–5 for a SOFT rule, else null
 * @param hours     the number for rules that have one (REST_TIME, MAX_HOURS_PER_DAY), else null
 * @param lawHours  the legal value (ArbZG) to show next to it, or null
 * @param onlyPercent  PREFERENCE_LEARNING: share of shifts from which "kann nur" is suggested, else null
 * @param likesPercent PREFERENCE_LEARNING: share from which "lieber" is suggested (below onlyPercent), else null
 * @param minShifts    PREFERENCE_LEARNING: at least this many care shifts before any suggestion; null = not set
 *                     (no minimum; no default number, set by the PDL)
 * @param minFreeWeekends   WEEKENDS: at least this many free weekends per care worker and month, else null
 * @param minWorkedWeekends WEEKENDS: at least this many worked weekends per care worker and month, else null
 * @param validFrom since when this setting applies; null = default, never changed by the PDL
 * @param isDefault true = no setting saved, the default applies
 * @param hasHours  the rule takes a number in hours (also when none is set yet, e.g. HOURS_NEAR_SOLL)
 * @param softOnly  the rule can only be soft (LIKES, HOME_STATION: wishes for the planner); HARD = 400
 */
record RuleSettingDto(String type, String label, String kind, boolean active, String strength, Integer weight,
                      BigDecimal hours, BigDecimal lawHours, Integer onlyPercent, Integer likesPercent,
                      Integer minShifts, Integer minFreeWeekends, Integer minWorkedWeekends, LocalDate validFrom,
                      boolean isDefault, boolean hasHours, boolean softOnly) {
}
