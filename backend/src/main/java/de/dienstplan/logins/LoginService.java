package de.dienstplan.logins;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.audit.AuditLog;
import de.dienstplan.tenant.TenantContext;
import de.dienstplan.web.FieldProblemException;

/** Public API: the home's logins and the "Plan bearbeiten" permission. Row-level security limits all to the home. */
@Service
public class LoginService {

    static final String AUDIT_ENTITY = "app_user";

    private final JdbcTemplate jdbc;
    private final AuditLog audit;

    LoginService(JdbcTemplate jdbc, AuditLog audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    /** Stores the name from the token for the logged-in user's login (only when it changed). */
    @Transactional
    public void rememberName(String keycloakId, String name) {
        if (name == null || name.isBlank() || TenantContext.currentHome().isEmpty()) {
            return;
        }
        jdbc.update("UPDATE app_user SET display_name = ? WHERE keycloak_id = ?::uuid AND display_name IS DISTINCT FROM ?",
                name.strip(), keycloakId, name.strip());
    }

    /** True if the logged-in user's login of this home has "Plan bearbeiten" (set by the PDL). */
    @Transactional(readOnly = true)
    public boolean currentUserCanEditPlan() {
        String sub = subject();
        if (sub == null || TenantContext.currentHome().isEmpty()) {
            return false;
        }
        return Boolean.TRUE.equals(jdbc.query("SELECT can_edit_plan FROM app_user WHERE keycloak_id = ?::uuid",
                (rs, n) -> rs.getBoolean(1), sub).stream().findFirst().orElse(false));
    }

    /** Logins of the home: PDL first, then WBL, then Mitarbeiter; by name, never-logged-in last. */
    @Transactional(readOnly = true)
    public List<LoginDto> list() {
        UUID home = home();
        String sub = subject();
        return jdbc.query("""
                        SELECT id, display_name, role, can_edit_plan, keycloak_id::text = ? AS own FROM app_user
                        WHERE home_id = ?
                        ORDER BY CASE role WHEN 'PDL' THEN 1 WHEN 'WBL' THEN 2 ELSE 3 END,
                                 display_name NULLS LAST, created_at""",
                (rs, n) -> new LoginDto(rs.getObject("id", UUID.class), rs.getString("display_name"), rs.getString("role"),
                        rs.getBoolean("can_edit_plan"), rs.getBoolean("own")), sub, home);
    }

    @Transactional
    public LoginDto setPlanPermission(UUID id, boolean canEditPlan) {
        UUID home = home();
        LoginDto before = find(home, id);
        if (!"WBL".equals(before.role())) {
            throw new FieldProblemException("canEditPlan", "PDL".equals(before.role())
                    ? "Die PDL darf den Plan immer bearbeiten"
                    : "Nur Logins mit der Rolle WBL können den Plan bearbeiten");
        }
        jdbc.update("UPDATE app_user SET can_edit_plan = ? WHERE home_id = ? AND id = ?", canEditPlan, home, id);
        LoginDto after = find(home, id);
        if (!before.equals(after)) {
            audit.record("UPDATE", AUDIT_ENTITY, id, Map.of("canEditPlan", before.canEditPlan()),
                    Map.of("canEditPlan", after.canEditPlan()));
        }
        return after;
    }

    private LoginDto find(UUID home, UUID id) {
        return list().stream().filter(l -> l.id().equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Login nicht gefunden"));
    }

    private static UUID home() {
        return TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Kein Haus zugeordnet"));
    }

    private static String subject() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth instanceof JwtAuthenticationToken token ? token.getToken().getSubject() : null;
    }
}
