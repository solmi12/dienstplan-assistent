package de.dienstplan.logins;

import java.util.UUID;

/**
 * One login of the home.
 *
 * @param displayName name from Keycloak at the last login, or null = never logged in yet
 * @param own         the login of the user asking
 */
public record LoginDto(UUID id, String displayName, String role, boolean canEditPlan, boolean own) {
}
