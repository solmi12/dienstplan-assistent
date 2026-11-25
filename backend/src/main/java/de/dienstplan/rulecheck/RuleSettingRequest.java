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
 */
record RuleSettingRequest(
        @NotNull(message = "An/Aus fehlt") Boolean active,
        Strength strength,
        @Min(value = 1, message = "Gewicht: 1 bis 5") @Max(value = 5, message = "Gewicht: 1 bis 5") Integer weight,
        @DecimalMin(value = "0", inclusive = false, message = "Stunden: mehr als 0")
        @DecimalMax(value = "24", message = "Stunden: höchstens 24") BigDecimal hours,
        @NotNull(message = "Gültig ab fehlt") LocalDate validFrom) {
}
