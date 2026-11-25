package de.dienstplan.employees;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * A contract as the PDL enters it, e.g. "Vollzeit", "40.00", WOCHE or "Minijob", "104.00", JAHR.
 *
 * @param hours     as written in the export, stored exactly, never recalculated
 * @param validFrom first day of this contract
 */
public record ContractRequest(
        @NotBlank(message = "Vertragsname fehlt") @Size(max = 100, message = "Vertragsname: höchstens 100 Zeichen") String name,
        @NotBlank(message = "Stunden fehlen")
        @Pattern(regexp = "\\d{1,4}(\\.\\d{1,2})?", message = "Stunden wie geschrieben, z. B. 40.00") String hours,
        @NotNull(message = "Zeitraum fehlt (WOCHE oder JAHR)") Period period,
        @NotNull(message = "Gültig ab fehlt") LocalDate validFrom) {

    /** What the hours refer to: "40,00 Std./Woche" or "104,00 Std./Jahr". */
    public enum Period { WOCHE, JAHR }
}
