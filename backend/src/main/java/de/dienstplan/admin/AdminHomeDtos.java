package de.dienstplan.admin;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Requests and answers of /api/admin/homes. Keycloak ids as text, so a wrong one gets a readable message. */
public final class AdminHomeDtos {

    private AdminHomeDtos() {
    }

    /** @param pdlKeycloakId the first PDL's user id from Keycloak (Users → the user → ID) */
    public record CreateHome(String name, String address, String pdlKeycloakId) {
    }

    /** @param role PDL, WBL or MITARBEITER (the Keycloak realm role must match; it decides the rights) */
    public record LinkUser(String keycloakId, String role) {
    }

    public record Home(UUID id, String name, String address, OffsetDateTime createdAt, long users) {
    }

    public record Linked(UUID homeId, UUID userId, String keycloakId, String role) {
    }
}
