package de.dienstplan.schedules;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Set one code on some days of one person (one entry per day; an entry there before is replaced).
 *
 * @param shiftCodeId any version of the code (each day gets the version valid that day); null = clear the days
 * @param buildingId  the station; null = the person's home station for care shifts, none for other codes
 */
record EntriesRequest(
        @NotNull(message = "Mitarbeiter fehlt") UUID employeeId,
        @NotEmpty(message = "Mindestens ein Tag") @Size(max = 31, message = "Höchstens 31 Tage auf einmal")
        List<@NotNull(message = "Tag fehlt") LocalDate> dates,
        UUID shiftCodeId,
        UUID buildingId) {
}
