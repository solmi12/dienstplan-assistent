package de.dienstplan.rulecheck;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * The whole staffing list of the home from {@code validFrom} on; the list before it ends the day before.
 * An empty list = no staffing from that day on.
 */
record StaffingRequest(
        @NotNull(message = "Gültig ab fehlt") LocalDate validFrom,
        @NotNull(message = "Liste fehlt (leere Liste erlaubt)")
        List<@Valid @NotNull(message = "Zeile fehlt") Line> requirements) {

    /**
     * @param buildingId     null = all stations together
     * @param idealFachkraft "better", optional; not below the minimum
     * @param idealHelfer    "better", optional; not below the minimum
     */
    record Line(
            UUID buildingId,
            @NotNull(message = "Dienst fehlt (FRUEH, SPAET, NACHT oder GETEILT)") StaffingDto.StaffingShift category,
            @NotNull(message = "Mindestens Fachkräfte fehlt") @Min(value = 0, message = "Fachkräfte: 0 oder mehr") Integer minFachkraft,
            @NotNull(message = "Mindestens Helfer fehlt") @Min(value = 0, message = "Helfer: 0 oder mehr") Integer minHelfer,
            @Min(value = 0, message = "Fachkräfte: 0 oder mehr") Integer idealFachkraft,
            @Min(value = 0, message = "Helfer: 0 oder mehr") Integer idealHelfer) {
    }
}
