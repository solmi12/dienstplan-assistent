package de.dienstplan.buildings;

import java.util.UUID;

/**
 * A station (table building) as the PDL sees it.
 *
 * @param code            short code as in the plan cells, e.g. AB
 * @param active          false = no longer used: hidden from selection, kept in old plans
 * @param staffingMissing true = no staffing numbers for this station yet ("Besetzung fehlt");
 *                        the PDL should set them on the staffing page
 */
public record StationDto(UUID id, String code, String name, boolean active, boolean staffingMissing) {
}
