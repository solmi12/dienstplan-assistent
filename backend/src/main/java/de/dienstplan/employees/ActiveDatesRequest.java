package de.dienstplan.employees;

import java.time.LocalDate;

import jakarta.validation.constraints.NotNull;

/**
 * "Aktiv ab" and "Aktiv bis" of a person, always both together (PUT /api/employees/{id}/active-dates).
 *
 * @param activeUntil null = open-ended
 */
public record ActiveDatesRequest(@NotNull(message = "Aktiv ab fehlt") LocalDate activeFrom, LocalDate activeUntil) {
}
