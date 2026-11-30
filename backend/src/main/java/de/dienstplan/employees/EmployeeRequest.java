package de.dienstplan.employees;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import de.dienstplan.rules.QualificationGroup;

/**
 * A person as the PDL enters it.
 *
 * @param title          free text ("Krankenschwester/Krankenpfleger"), display only; may be empty
 * @param group          what the person counts as for the rules; null = "Gruppe fehlt", to be set by PDL
 * @param homeBuildingId   the person's home station, or null (not set yet)
 * @param otherBuildingIds other stations the person also works in. On update, null = keep as it is;
 *                         an empty list removes them. The home station in this list is ignored.
 * @param contract         only when creating: the first contract, optional. Later changes go to /contracts.
 * @param activeFrom       only when creating, required: "Aktiv ab". Later changes go to /active-dates.
 * @param activeUntil      only when creating, optional: "Aktiv bis" (null = open-ended)
 */
public record EmployeeRequest(
        @NotBlank(message = "Name fehlt") @Size(max = 200, message = "Name: höchstens 200 Zeichen") String name,
        @Size(max = 200, message = "Titel: höchstens 200 Zeichen") String title,
        QualificationGroup group,
        UUID homeBuildingId,
        List<UUID> otherBuildingIds,
        @Valid ContractRequest contract,
        LocalDate activeFrom,
        LocalDate activeUntil) {
}
