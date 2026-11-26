package de.dienstplan.rulecheck;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * A plan to check: every day from {@code from} to {@code to} (inclusive) is checked, also days without
 * entries (staffing). Employees, codes and settings are read from the database.
 */
public record RuleCheckRequest(
        @NotNull(message = "Von fehlt") LocalDate from,
        @NotNull(message = "Bis fehlt") LocalDate to,
        @NotNull(message = "Einträge fehlen (leere Liste erlaubt)") List<@Valid @NotNull(message = "Eintrag fehlt") Entry> assignments) {

    /**
     * One cell of the plan.
     *
     * @param buildingId where the person works; needed for care shifts so they count for that building's
     *                   staffing. Null = no building (e.g. Urlaub, Frei).
     */
    public record Entry(
            @NotNull(message = "Mitarbeiter fehlt") UUID employeeId,
            @NotNull(message = "Datum fehlt") LocalDate date,
            @NotNull(message = "Dienst fehlt") UUID shiftCodeId,
            UUID buildingId) {
    }
}
