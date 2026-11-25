package de.dienstplan.audit;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import de.dienstplan.tenant.TenantContext;
import tools.jackson.databind.ObjectMapper;

/**
 * Writes one audit_log row per change, in the caller's transaction: action, entity, the logged-in user
 * (app_user of the current home) and the entity before / after as JSON.
 */
@Component
public class AuditLog {

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public AuditLog(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * @param before the entity before the change, or null (created)
     * @param after  the entity after the change, or null (deleted)
     */
    public void record(String action, String entity, UUID entityId, Object before, Object after) {
        UUID home = TenantContext.currentHome()
                .orElseThrow(() -> new IllegalStateException("Audit without a home"));
        jdbc.update("""
                        INSERT INTO audit_log (home_id, user_id, action, entity, entity_id, before, after)
                        VALUES (?, ?, ?, ?, ?, ?::jsonb, ?::jsonb)""",
                home, currentAppUser(), action, entity, entityId, toJson(before), toJson(after));
    }

    /** The app_user row of the logged-in user in this home (row-level security limits the lookup). */
    private UUID currentAppUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth instanceof JwtAuthenticationToken token)) {
            return null;
        }
        List<UUID> ids = jdbc.queryForList("SELECT id FROM app_user WHERE keycloak_id = ?::uuid",
                UUID.class, token.getToken().getSubject());
        return ids.isEmpty() ? null : ids.getFirst();
    }

    private String toJson(Object value) {
        return value == null ? null : json.writeValueAsString(value);
    }
}
