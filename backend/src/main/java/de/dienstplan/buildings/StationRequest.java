package de.dienstplan.buildings;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * A new station or a new name for one.
 *
 * @param code short code as in the plan cells, e.g. AB ("F6 AB")
 * @param name e.g. Altbau
 */
public record StationRequest(
        @NotBlank(message = "Kürzel fehlt") @Size(max = 10, message = "Kürzel: höchstens 10 Zeichen")
        @Pattern(regexp = "\\S+", message = "Kürzel ohne Leerzeichen") String code,
        @NotBlank(message = "Name fehlt") @Size(max = 100, message = "Name: höchstens 100 Zeichen") String name) {
}
