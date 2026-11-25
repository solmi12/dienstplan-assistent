package de.dienstplan.rulecheck;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** The whole staffing list of the home; replaces the saved one. An empty list removes all lines. */
record StaffingRequest(
        @NotNull(message = "Liste fehlt (leere Liste erlaubt)")
        List<@Valid @NotNull(message = "Zeile fehlt") Line> requirements) {

    /** @param buildingId null = all buildings together */
    record Line(
            UUID buildingId,
            @NotNull(message = "Wochentag fehlt")
            @Min(value = 1, message = "Wochentag: 1 (Montag) bis 7 (Sonntag)")
            @Max(value = 7, message = "Wochentag: 1 (Montag) bis 7 (Sonntag)") Integer weekday,
            @NotNull(message = "Dienst fehlt (FRUEH, SPAET, NACHT oder GETEILT)") StaffingDto.StaffingShift category,
            @NotNull(message = "Mindestens Personen fehlt") @Min(value = 0, message = "Personen: 0 oder mehr") Integer minTotal,
            @NotNull(message = "Mindestens Fachkräfte fehlt") @Min(value = 0, message = "Fachkräfte: 0 oder mehr") Integer minFachkraft) {
    }
}
