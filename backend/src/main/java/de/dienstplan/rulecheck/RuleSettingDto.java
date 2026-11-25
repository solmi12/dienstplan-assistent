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
 * @param validFrom since when this setting applies; null = default, never changed by the PDL
 * @param isDefault true = no setting saved, the default applies
 */
record RuleSettingDto(String type, String label, String kind, boolean active, String strength, Integer weight,
                      BigDecimal hours, BigDecimal lawHours, LocalDate validFrom, boolean isDefault) {
}
