package de.dienstplan.rules;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

/**
 * A person as the rules see them.
 *
 * @param qualification the group the PDL picked, or null = "Gruppe fehlt"
 * @param buildings     every building where this person may work, home building included
 * @param canOnly       the shifts this person can work, or null = no limit
 * @param activeFrom    first day the person belongs to the home ("Aktiv ab"), or null = no limit
 * @param activeUntil   last day ("Aktiv bis"), or null = open-ended
 */
public record Employee(UUID id, String name, QualificationGroup qualification, UUID homeBuildingId,
                       Set<UUID> buildings, CanOnly canOnly, LocalDate activeFrom, LocalDate activeUntil) {

    public Employee {
        buildings = Set.copyOf(buildings);
    }

    /** A person without a "can only" limit. */
    public Employee(UUID id, String name, QualificationGroup qualification, UUID homeBuildingId, Set<UUID> buildings) {
        this(id, name, qualification, homeBuildingId, buildings, null, null, null);
    }

    /** A person without active dates (always active). */
    public Employee(UUID id, String name, QualificationGroup qualification, UUID homeBuildingId, Set<UUID> buildings,
                    CanOnly canOnly) {
        this(id, name, qualification, homeBuildingId, buildings, canOnly, null, null);
    }

    public Employee withCanOnly(CanOnly limit) {
        return new Employee(id, name, qualification, homeBuildingId, buildings, limit, activeFrom, activeUntil);
    }

    public Employee withActiveDates(LocalDate from, LocalDate until) {
        return new Employee(id, name, qualification, homeBuildingId, buildings, canOnly, from, until);
    }

    /** True if the person belongs to the home on that day. */
    public boolean isActiveOn(LocalDate day) {
        return (activeFrom == null || !day.isBefore(activeFrom)) && (activeUntil == null || !day.isAfter(activeUntil));
    }
}
