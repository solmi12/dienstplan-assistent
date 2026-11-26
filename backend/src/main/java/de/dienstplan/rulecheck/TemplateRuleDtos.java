package de.dienstplan.rulecheck;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import de.dienstplan.rules.Strength;

/** Requests and answers of the template rules API. */
final class TemplateRuleDtos {

    /**
     * A template the PDL can add rules from.
     *
     * @param param             COUNT (a number), WEEKDAYS or SHIFTS (after / next)
     * @param countLabel        unit of the number, e.g. "Tage"; null if no number
     * @param suggestedCount    suggestion from the project plan, or null
     * @param suggestedStrength suggestion from the project plan, or null
     */
    record TemplateDto(String template, String label, String param, String countLabel, Integer minCount,
                       Integer suggestedCount, String suggestedStrength) {
    }

    /**
     * A rule the PDL added, as valid on a day.
     *
     * @param id         stays the same over all versions of this rule
     * @param employeeId only this person, or null = everybody
     * @param count      the number (COUNT templates), else null
     * @param weekdays   NEVER_ON_WEEKDAYS, else empty
     * @param after      NOT_NEXT_DAY: the first shift, else null
     * @param next       NOT_NEXT_DAY: the shift not allowed on the next day, else null
     * @param weight     1–5 for a soft rule, else null
     * @param validTo    last day, or null = open end
     */
    record RuleDto(UUID id, String template, String label, UUID employeeId, Integer count, List<DayOfWeek> weekdays,
                   Shift after, Shift next, String strength, Integer weight, LocalDate validFrom, LocalDate validTo) {
    }

    /** The shifts the NOT_NEXT_DAY template takes. */
    enum Shift { FRUEH, SPAET, NACHT, GETEILT }

    /**
     * A new rule, or a new version of one from {@code validFrom} on. Fill what the template needs:
     * count, weekdays, or after + next.
     */
    record RuleRequest(
            @NotNull(message = "Vorlage fehlt") RuleTemplate template,
            UUID employeeId,
            @Min(value = 0, message = "Zahl: 0 oder mehr") @Max(value = 31, message = "Zahl: höchstens 31") Integer count,
            List<DayOfWeek> weekdays,
            Shift after,
            Shift next,
            @NotNull(message = "Hart oder weich fehlt") Strength strength,
            @Min(value = 1, message = "Gewicht: 1 bis 5") @Max(value = 5, message = "Gewicht: 1 bis 5") Integer weight,
            @NotNull(message = "Gültig ab fehlt") LocalDate validFrom) {
    }

    /** Ends a rule: {@code lastDay} is the last day it applies. */
    record EndRequest(@NotNull(message = "Letzter Tag fehlt") LocalDate lastDay) {
    }

    private TemplateRuleDtos() {
    }
}
