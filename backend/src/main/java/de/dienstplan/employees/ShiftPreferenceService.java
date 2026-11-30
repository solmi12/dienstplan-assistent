package de.dienstplan.employees;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.audit.AuditLog;
import de.dienstplan.tenant.TenantContext;

/**
 * "Kann nur" and "lieber" (table preference, types ONLY and LIKES, at most one of each per person).
 * The PDL sets, confirms or removes them; whatever the PDL saves is confirmed. Unconfirmed rows are
 * suggestions learned from the imported plans ({@link #applyLearned}). Confirmed rows are never changed
 * by learning. No row = no restriction / no wish.
 */
@Service
public class ShiftPreferenceService {

    /** What learning found for one person: one type with its shifts, or nothing. */
    public record Learned(PreferenceType type, Set<ShiftKind> shifts) {
    }

    /** A row that learning wrote or changed. */
    public record Written(PreferenceType type, ShiftPreferenceDto preference) {
    }

    private static final String SELECT = """
            SELECT e.id, e.name, p.value, p.confirmed FROM preference p JOIN employee e ON e.id = p.employee_id
            WHERE p.home_id = ? AND p.type = ?""";

    private final JdbcTemplate jdbc;
    private final AuditLog audit;

    ShiftPreferenceService(JdbcTemplate jdbc, AuditLog audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    /** Employees who have not left (Aktiv bis empty or today or later) with a row of this type, sorted by name. */
    @Transactional(readOnly = true)
    public List<ShiftPreferenceDto> list(PreferenceType type, boolean onlyUnconfirmed) {
        UUID home = home();
        return jdbc.query(SELECT + " AND (e.active_until IS NULL OR e.active_until >= CURRENT_DATE)" + (onlyUnconfirmed ? " AND NOT p.confirmed" : "") + " ORDER BY e.name",
                (rs, n) -> dto(rs), home, type.name());
    }

    /** The PDL sets or confirms: always confirmed afterwards. */
    @Transactional
    public ShiftPreferenceDto set(PreferenceType type, UUID employeeId, Set<ShiftKind> shifts) {
        UUID home = home();
        checkEmployee(employeeId);
        ShiftPreferenceDto before = find(home, type, employeeId);
        save(home, type, employeeId, shifts, true);
        ShiftPreferenceDto after = find(home, type, employeeId);
        audit.record(before == null ? "CREATE" : "UPDATE", type.auditEntity, employeeId, before, after);
        return after;
    }

    /** Removes the row (restriction, wish or suggestion). */
    @Transactional
    public void remove(PreferenceType type, UUID employeeId) {
        UUID home = home();
        checkEmployee(employeeId);
        delete(home, type, employeeId, find(home, type, employeeId));
    }

    /**
     * Applies what learning found for one person. Per type: a confirmed row stays as it is; otherwise the
     * row becomes the learned suggestion (unconfirmed), or is removed if that type is not suggested.
     *
     * @param learned null = no suggestion
     * @return the rows written or changed (not the removed ones)
     */
    @Transactional
    public List<Written> applyLearned(UUID employeeId, Learned learned) {
        UUID home = home();
        List<Written> written = new ArrayList<>();
        for (PreferenceType type : PreferenceType.values()) {
            ShiftPreferenceDto before = find(home, type, employeeId);
            if (before != null && before.confirmed()) {
                continue;
            }
            Set<ShiftKind> wanted = learned != null && learned.type() == type ? learned.shifts() : null;
            if (wanted == null) {
                delete(home, type, employeeId, before);
            } else if (before == null || !Set.copyOf(before.shifts()).equals(wanted)) {
                save(home, type, employeeId, wanted, false);
                ShiftPreferenceDto after = find(home, type, employeeId);
                audit.record("SUGGEST", type.auditEntity, employeeId, before, after);
                written.add(new Written(type, after));
            }
        }
        return written;
    }

    private void delete(UUID home, PreferenceType type, UUID employeeId, ShiftPreferenceDto before) {
        if (before == null) {
            return;
        }
        jdbc.update("DELETE FROM preference WHERE home_id = ? AND employee_id = ? AND type = ?", home, employeeId, type.name());
        audit.record("DELETE", type.auditEntity, employeeId, before, null);
    }

    private void save(UUID home, PreferenceType type, UUID employeeId, Set<ShiftKind> shifts, boolean confirmed) {
        String value = EnumSet.copyOf(shifts).stream().map(Enum::name).collect(Collectors.joining(","));
        String strength = type == PreferenceType.ONLY ? "HARD" : "SOFT";
        int updated = jdbc.update("UPDATE preference SET value = ?, confirmed = ?, strength = ? WHERE home_id = ? AND employee_id = ? AND type = ?",
                value, confirmed, strength, home, employeeId, type.name());
        if (updated == 0) {
            jdbc.update("INSERT INTO preference (home_id, employee_id, type, value, strength, confirmed) VALUES (?, ?, ?, ?, ?, ?)",
                    home, employeeId, type.name(), value, strength, confirmed);
        }
    }

    private ShiftPreferenceDto find(UUID home, PreferenceType type, UUID employeeId) {
        return jdbc.query(SELECT + " AND p.employee_id = ?", (rs, n) -> dto(rs), home, type.name(), employeeId)
                .stream().findFirst().orElse(null);
    }

    private static ShiftPreferenceDto dto(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ShiftPreferenceDto(rs.getObject("id", UUID.class), rs.getString("name"), shifts(rs.getString("value")),
                rs.getBoolean("confirmed"));
    }

    /** Row-level security hides other homes' employees: "not found". */
    private void checkEmployee(UUID employeeId) {
        Boolean exists = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM employee WHERE id = ?)", Boolean.class, employeeId);
        if (!Boolean.TRUE.equals(exists)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Mitarbeiter nicht gefunden");
        }
    }

    private static List<ShiftKind> shifts(String value) {
        List<ShiftKind> result = new ArrayList<>(Arrays.stream(value.split(",")).map(ShiftKind::valueOf).toList());
        result.sort(null);
        return result;
    }

    private static UUID home() {
        return TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
    }
}
