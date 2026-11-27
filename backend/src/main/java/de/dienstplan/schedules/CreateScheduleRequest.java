package de.dienstplan.schedules;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** @param month e.g. "2027-01" */
record CreateScheduleRequest(
        @NotNull(message = "Monat fehlt")
        @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])", message = "Monat bitte als Jahr-Monat angeben, z. B. 2027-01") String month) {
}
