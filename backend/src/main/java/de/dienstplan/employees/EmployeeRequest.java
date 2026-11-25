package de.dienstplan.employees;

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
 * @param homeBuildingId the person's home building, or null (not set yet)
 * @param contract       only when creating: the first contract, optional. Later changes go to /contracts.
 */
public record EmployeeRequest(
        @NotBlank(message = "Name fehlt") @Size(max = 200, message = "Name: höchstens 200 Zeichen") String name,
        @Size(max = 200, message = "Titel: höchstens 200 Zeichen") String title,
        QualificationGroup group,
        UUID homeBuildingId,
        @Valid ContractRequest contract) {
}
