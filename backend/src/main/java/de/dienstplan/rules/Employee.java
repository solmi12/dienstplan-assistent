package de.dienstplan.rules;

import java.util.Set;
import java.util.UUID;

/**
 * A person as the rules see them.
 *
 * @param qualification the group the PDL picked, or null = "Gruppe fehlt"
 * @param buildings     every building where this person may work, home building included
 * @param canOnly       the shifts this person can work, or null = no limit
 */
public record Employee(UUID id, String name, QualificationGroup qualification, UUID homeBuildingId,
                       Set<UUID> buildings, CanOnly canOnly) {

    public Employee {
        buildings = Set.copyOf(buildings);
    }

    /** A person without a "can only" limit. */
    public Employee(UUID id, String name, QualificationGroup qualification, UUID homeBuildingId, Set<UUID> buildings) {
        this(id, name, qualification, homeBuildingId, buildings, null);
    }

    public Employee withCanOnly(CanOnly limit) {
        return new Employee(id, name, qualification, homeBuildingId, buildings, limit);
    }
}
