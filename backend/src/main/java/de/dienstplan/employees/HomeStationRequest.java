package de.dienstplan.employees;

import java.util.UUID;

/** PUT /api/employees/{id}/home-station. @param buildingId the new home station, or null = none */
public record HomeStationRequest(UUID buildingId) {
}
