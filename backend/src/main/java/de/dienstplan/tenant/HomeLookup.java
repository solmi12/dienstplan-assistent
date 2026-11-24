package de.dienstplan.tenant;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Finds the home of a Keycloak user via the database function home_of_user (Flyway V3). */
@Component
public class HomeLookup {

    private final JdbcTemplate jdbc;

    public HomeLookup(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UUID> homeOf(UUID keycloakId) {
        return Optional.ofNullable(jdbc.queryForObject("SELECT home_of_user(?)", UUID.class, keycloakId));
    }
}
