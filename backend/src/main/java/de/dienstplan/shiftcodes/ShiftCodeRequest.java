package de.dienstplan.shiftcodes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * What the PDL sends to create or change a code (the fields of the "Dienste" screen).
 * Empty allowedQualifications / building = not set yet. kind and locked follow from the category.
 * Yes/no fields may be left out and then mean "no".
 *
 * @param hours     paid hours as in the legend, e.g. "7.00" (stored as written, never recalculated)
 * @param blocksDay "Ganzer Tag – kein Dienst daneben"; left out = yes for ABWESEND, SCHULE and WF (Wunsch Frei), else no
 * @param validFrom from when this version applies
 */
public record ShiftCodeRequest(
        @NotBlank(message = "Kürzel fehlt") @Size(max = 20, message = "Kürzel: höchstens 20 Zeichen")
        @Pattern(regexp = "\\S+", message = "Kürzel ohne Leerzeichen") String code,
        @NotBlank(message = "Bezeichnung fehlt") @Size(max = 100, message = "Bezeichnung: höchstens 100 Zeichen") String label,
        @NotNull(message = "Kategorie fehlt") ShiftCategory category,
        LocalTime start, LocalTime end, LocalTime start2, LocalTime end2,
        @PositiveOrZero(message = "Pause darf nicht negativ sein") Integer breakMinutes,
        @Pattern(regexp = "\\d{1,2}(\\.\\d{1,2})?", message = "Stunden wie in der Legende, z. B. 7.00") String hours,
        Boolean countsForCare,
        List<@Pattern(regexp = "FACHKRAFT|HELFER|AZUBI|VERWALTUNG|SONSTIGE",
                message = "Erlaubt: FACHKRAFT, HELFER, AZUBI, VERWALTUNG, SONSTIGE") String> allowedQualifications,
        UUID buildingId,
        Boolean allBuildings,
        Boolean blocksDay,
        @NotNull(message = "Gültig ab fehlt") LocalDate validFrom) {

    /** Checks that need more than one field. Empty list = fine. */
    List<String> problems() {
        List<String> problems = new ArrayList<>();
        if ((start == null) != (end == null)) {
            problems.add("Beginn und Ende gehören zusammen");
        }
        if ((start2 == null) != (end2 == null)) {
            problems.add("Zweiter Zeitraum braucht Beginn und Ende");
        }
        if (start2 != null && start == null) {
            problems.add("Zweiter Zeitraum nur zusammen mit dem ersten");
        }
        if (buildingId != null && isAllBuildings()) {
            problems.add("Entweder eine Station oder alle Stationen");
        }
        if (allowedQualifications != null && allowedQualifications.isEmpty()) {
            problems.add("Wer darf den Dienst machen: mindestens eine Auswahl, oder leer lassen (noch nicht festgelegt)");
        }
        return problems;
    }

    boolean isCountsForCare() {
        return Boolean.TRUE.equals(countsForCare);
    }

    boolean isAllBuildings() {
        return Boolean.TRUE.equals(allBuildings);
    }

    BigDecimal hoursValue() {
        return hours == null || hours.isBlank() ? null : new BigDecimal(hours).setScale(2);
    }
}
