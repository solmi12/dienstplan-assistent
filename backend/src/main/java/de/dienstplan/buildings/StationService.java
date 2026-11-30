package de.dienstplan.buildings;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.audit.AuditLog;
import de.dienstplan.tenant.TenantContext;

/**
 * Stations of a home (table building). Added and renamed by the PDL (later also created by the Excel
 * import), deactivated instead of deleted. Every change is written to the audit log.
 */
@Service
public class StationService {

    static final String AUDIT_ENTITY = "building";

    private static final String SELECT = """
            SELECT b.id, b.code, b.name, b.active,
                   NOT EXISTS (SELECT 1 FROM requirement r WHERE r.building_id = b.id
                               AND (r.valid_to IS NULL OR r.valid_to >= CURRENT_DATE)) AS staffing_missing
            FROM building b WHERE b.home_id = ?""";

    private final JdbcTemplate jdbc;
    private final AuditLog audit;

    StationService(JdbcTemplate jdbc, AuditLog audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    /** Sorted by code. Inactive stations only if asked. */
    @Transactional(readOnly = true)
    public List<StationDto> list(boolean includeInactive) {
        return TenantContext.currentHome()
                .map(home -> jdbc.query(SELECT + (includeInactive ? "" : " AND b.active") + " ORDER BY b.code",
                        (rs, n) -> new StationDto(rs.getObject("id", UUID.class), rs.getString("code"),
                                rs.getString("name"), rs.getBoolean("active"), rs.getBoolean("staffing_missing")), home))
                .orElse(List.of());
    }

    @Transactional
    public StationDto create(StationRequest request) {
        UUID home = home();
        String code = request.code().trim();
        checkCodeFree(home, code, null);
        UUID id = jdbc.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, ?, ?) RETURNING id",
                UUID.class, home, code, request.name().trim());
        StationDto after = get(home, id);
        audit.record("CREATE", AUDIT_ENTITY, id, null, after);
        return after;
    }

    @Transactional
    public StationDto rename(UUID id, StationRequest request) {
        UUID home = home();
        StationDto before = get(home, id);
        String code = request.code().trim();
        checkCodeFree(home, code, id);
        jdbc.update("UPDATE building SET code = ?, name = ? WHERE id = ?", code, request.name().trim(), id);
        StationDto after = get(home, id);
        audit.record("UPDATE", AUDIT_ENTITY, id, before, after);
        return after;
    }

    /** Not the last active station, and not while employees who have not left have it as home station. */
    @Transactional
    public StationDto deactivate(UUID id) {
        UUID home = home();
        StationDto before = get(home, id);
        if (!before.active()) {
            return before;
        }
        Integer active = jdbc.queryForObject("SELECT count(*) FROM building WHERE home_id = ? AND active", Integer.class, home);
        if (active != null && active <= 1) {
            throw conflict("Das ist die letzte aktive Station. Jedes Haus braucht mindestens eine.");
        }
        Integer people = jdbc.queryForObject(
                "SELECT count(*) FROM employee WHERE home_id = ? AND home_building_id = ? AND (active_until IS NULL OR active_until >= CURRENT_DATE)", Integer.class, home, id);
        if (people != null && people > 0) {
            throw conflict((people == 1
                    ? "1 aktive Person hat %2$s als Stammstation. Bitte zuerst die Stammstation ändern."
                    : "%1$d aktive Personen haben %2$s als Stammstation. Bitte zuerst ihre Stammstation ändern.")
                    .formatted(people, before.name()));
        }
        return setActive(home, before, false);
    }

    @Transactional
    public StationDto activate(UUID id) {
        UUID home = home();
        StationDto before = get(home, id);
        return before.active() ? before : setActive(home, before, true);
    }

    private StationDto setActive(UUID home, StationDto before, boolean active) {
        jdbc.update("UPDATE building SET active = ? WHERE id = ?", active, before.id());
        StationDto after = get(home, before.id());
        audit.record(active ? "ACTIVATE" : "DEACTIVATE", AUDIT_ENTITY, before.id(), before, after);
        return after;
    }

    private void checkCodeFree(UUID home, String code, UUID except) {
        Boolean taken = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM building WHERE home_id = ? AND lower(code) = lower(?) AND id IS DISTINCT FROM ?)",
                Boolean.class, home, code, except);
        if (Boolean.TRUE.equals(taken)) {
            throw conflict("Kürzel %s gibt es schon".formatted(code));
        }
    }

    private StationDto get(UUID home, UUID id) {
        return jdbc.query(SELECT + " AND b.id = ?",
                        (rs, n) -> new StationDto(rs.getObject("id", UUID.class), rs.getString("code"),
                                rs.getString("name"), rs.getBoolean("active"), rs.getBoolean("staffing_missing")), home, id)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Station nicht gefunden"));
    }

    private static UUID home() {
        return TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
