package de.dienstplan.employees;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import de.dienstplan.employees.ContractRequest.Period;
import de.dienstplan.rules.QualificationGroup;

/**
 * A person as the API shows them.
 *
 * @param group            null = "Gruppe fehlt"
 * @param otherBuildingIds stations the person also works in (besides the home station), sorted by code
 * @param contract     the contract valid today, or the next one if it starts later; null = none
 * @param missingSetup what the PDL still has to set: GROUP and/or CONTRACT
 * @param needsSetup   true if missingSetup is not empty (the screen shows a warning)
 * @param active       worked out from the dates: active today ("Aktiv ab" <= today <= "Aktiv bis")
 * @param activeFrom   "Aktiv ab", always set
 * @param activeUntil  "Aktiv bis", or null = open-ended
 * @param anonymized   name and title removed on request (GDPR Art. 17); the person can no longer be changed
 */
public record EmployeeDto(UUID id, String name, String title, QualificationGroup group, UUID homeBuildingId,
                          List<UUID> otherBuildingIds, boolean active, LocalDate activeFrom, LocalDate activeUntil,
                          ContractDto contract, List<String> missingSetup, boolean needsSetup, boolean anonymized) {

    /** @param hours exactly as stored, e.g. "40.00" */
    public record ContractDto(UUID id, String name, String hours, Period period, LocalDate validFrom,
                              LocalDate validTo) {
    }

    static EmployeeDto of(UUID id, String name, String title, QualificationGroup group, UUID homeBuildingId,
                          List<UUID> otherBuildingIds, LocalDate activeFrom, LocalDate activeUntil, ContractDto contract,
                          boolean anonymized) {
        List<String> missing = new ArrayList<>();
        if (group == null) {
            missing.add("GROUP");
        }
        if (contract == null) {
            missing.add("CONTRACT");
        }
        return new EmployeeDto(id, name, title, group, homeBuildingId, List.copyOf(otherBuildingIds),
                isActiveOn(activeFrom, activeUntil, LocalDate.now()), activeFrom, activeUntil, contract,
                List.copyOf(missing), !missing.isEmpty(), anonymized);
    }

    /** True if a person with these dates belongs to the home on that day. */
    static boolean isActiveOn(LocalDate from, LocalDate until, LocalDate day) {
        return !day.isBefore(from) && (until == null || !day.isAfter(until));
    }
}
