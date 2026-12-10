package de.dienstplan.admin;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.admin.AdminHomeDtos.CreateHome;
import de.dienstplan.admin.AdminHomeDtos.Home;
import de.dienstplan.admin.AdminHomeDtos.LinkUser;
import de.dienstplan.admin.AdminHomeDtos.Linked;
import de.dienstplan.web.FieldProblemException;

/** First-run setup: creates homes and links Keycloak logins to them (only via the V20 database functions). */
@Service
class AdminHomeService {

    static final Set<String> ROLES = Set.of("PDL", "WBL", "MITARBEITER");

    private final JdbcTemplate jdbc;

    AdminHomeService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<Home> homes() {
        return jdbc.query("SELECT id, name, address, created_at, users FROM admin_list_homes()", (rs, n) -> new Home(
                rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("address"),
                rs.getObject("created_at", java.time.OffsetDateTime.class), rs.getLong("users")));
    }

    /** A new home with its first PDL. */
    @Transactional
    public Linked create(CreateHome request, UUID admin) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new FieldProblemException("name", "Name des Hauses fehlt");
        }
        UUID pdl = keycloakId("pdlKeycloakId", request.pdlKeycloakId());
        notLinkedYet(pdl);
        String address = request.address() == null || request.address().isBlank() ? null : request.address().trim();
        try {
            return jdbc.queryForObject("SELECT home_id, user_id FROM admin_create_home(?, ?, ?, ?)",
                    (rs, n) -> new Linked(rs.getObject("home_id", UUID.class), rs.getObject("user_id", UUID.class),
                            pdl.toString(), "PDL"),
                    request.name().trim(), address, pdl, admin);
        } catch (DuplicateKeyException e) {
            throw alreadyLinked();
        }
    }

    /** One more login for an existing home. */
    @Transactional
    public Linked link(UUID home, LinkUser request, UUID admin) {
        UUID keycloak = keycloakId("keycloakId", request == null ? null : request.keycloakId());
        String role = request.role() == null ? "" : request.role().trim().toUpperCase(java.util.Locale.ROOT);
        if (!ROLES.contains(role)) {
            throw new FieldProblemException("role", "Rolle bitte PDL, WBL oder MITARBEITER");
        }
        notLinkedYet(keycloak);
        UUID user;
        try {
            user = jdbc.queryForObject("SELECT admin_link_user(?, ?, ?, ?)", UUID.class, home, keycloak, role, admin);
        } catch (DuplicateKeyException e) {
            throw alreadyLinked();
        }
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Dieses Haus gibt es nicht");
        }
        return new Linked(home, user, keycloak.toString(), role);
    }

    private void notLinkedYet(UUID keycloak) {
        if (jdbc.queryForObject("SELECT home_of_user(?)", UUID.class, keycloak) != null) {
            throw alreadyLinked();
        }
    }

    private static ResponseStatusException alreadyLinked() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Dieser Login gehört schon zu einem Haus");
    }

    private static UUID keycloakId(String field, String text) {
        if (text == null || text.isBlank()) {
            throw new FieldProblemException(field, "Benutzer-ID aus Keycloak fehlt");
        }
        try {
            return UUID.fromString(text.trim());
        } catch (IllegalArgumentException e) {
            throw new FieldProblemException(field, "Das ist keine Benutzer-ID aus Keycloak (Form 8-4-4-4-12 Zeichen)");
        }
    }
}
