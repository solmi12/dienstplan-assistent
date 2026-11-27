package de.dienstplan.rulecheck;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import de.dienstplan.rules.Strength;

/**
 * A change of one catalogue entry, from a date on.
 *
 * @param strength HARD or SOFT; needed for a RULE, ignored for a SWITCH
 * @param weight   1–5, needed when SOFT
 * @param hours    needed for rules with a number (REST_TIME, MAX_HOURS_PER_DAY), else ignored
 * @param onlyPercent  needed for PREFERENCE_LEARNING ("kann nur" from this share), else ignored
 * @param likesPercent needed for PREFERENCE_LEARNING ("lieber" from this share, below onlyPercent), else ignored
 * @param minShifts    PREFERENCE_LEARNING, optional: at least this many care shifts; null = no minimum
 * @param minFreeWeekends   needed for WEEKENDS (0 = no minimum), else ignored
 * @param minWorkedWeekends needed for WEEKENDS (0 = no minimum), else ignored; together with minFreeWeekends at most 4
 */
record RuleSettingRequest(
        @NotNull(message = "An/Aus fehlt") Boolean active,
        Strength strength,
        @Min(value = 1, message = "Gewicht: 1 bis 5") @Max(value = 5, message = "Gewicht: 1 bis 5") Integer weight,
        @DecimalMin(value = "0", inclusive = false, message = "Stunden: mehr als 0")
        @DecimalMax(value = "24", message = "Stunden: höchstens 24") BigDecimal hours,
        @Min(value = 1, message = "Prozent: 1 bis 100") @Max(value = 100, message = "Prozent: 1 bis 100") Integer onlyPercent,
        @Min(value = 1, message = "Prozent: 1 bis 100") @Max(value = 100, message = "Prozent: 1 bis 100") Integer likesPercent,
        @Min(value = 1, message = "Mindestens 1 Dienst (oder leer lassen)") Integer minShifts,
        @Min(value = 0, message = "Freie Wochenenden: 0 oder mehr") Integer minFreeWeekends,
        @Min(value = 0, message = "Gearbeitete Wochenenden: 0 oder mehr") Integer minWorkedWeekends,
        @NotNull(message = "Gültig ab fehlt") LocalDate validFrom) {
}
