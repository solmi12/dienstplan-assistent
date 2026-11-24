package de.dienstplan.rules;

import java.util.Set;
import java.util.UUID;

/**
 * A person as the rules see them.
 *
 * @param buildings every building where this person may work, home building included
 */
public record Employee(UUID id, String name, QualificationGroup qualification, UUID homeBuildingId,
                       Set<UUID> buildings) {

    public Employee {
        buildings = Set.copyOf(buildings);
    }
}
