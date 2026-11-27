package de.dienstplan.replacement;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Who is absent on which days. Each day must lie in a month with a saved plan.
 *
 * @param dates one or more days (duplicates are ignored), at most 31
 */
record ReplacementRequest(
        @NotNull(message = "Wer fehlt?") UUID absentEmployeeId,
        @NotEmpty(message = "Mindestens ein Tag") @Size(max = 31, message = "Höchstens 31 Tage auf einmal")
        List<@NotNull(message = "Tag fehlt") LocalDate> dates) {
}
