package de.dienstplan.rulecheck;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.audit.AuditLog;
import de.dienstplan.tenant.TenantContext;

/**
 * The staffing page (table requirement). The PDL saves the whole list at once; it replaces the old one
 * in one transaction, with before and after in the audit log. No default numbers: the PDL sets them.
 */
@Service
class StaffingService {

    static final String AUDIT_ENTITY = "requirement";

    /** Buildings by code (all-buildings lines last), then weekday, then shift. */
    private static final String SELECT = """
            SELECT r.id, r.building_id, r.weekday, r.category, r.min_total, r.min_fachkraft
            FROM requirement r LEFT JOIN building b ON b.id = r.building_id
            WHERE r.home_id = ?
            ORDER BY b.code NULLS LAST, r.weekday,
                     array_position(ARRAY['FRUEH', 'SPAET', 'NACHT', 'GETEILT']::varchar[], r.category)""";

    private final JdbcTemplate jdbc;
    private final AuditLog audit;

    StaffingService(JdbcTemplate jdbc, AuditLog audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<StaffingDto> list() {
        return TenantContext.currentHome().map(this::list).orElse(List.of());
    }

    @Transactional
    public List<StaffingDto> replace(StaffingRequest request) {
        UUID home = TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
        Set<UUID> buildings = new HashSet<>(jdbc.queryForList("SELECT id FROM building WHERE home_id = ?", UUID.class, home));

        record Key(UUID building, int weekday, StaffingDto.StaffingShift category) {
        }
        Set<Key> seen = new HashSet<>();
        List<StaffingRequest.Line> lines = request.requirements();
        for (int i = 0; i < lines.size(); i++) {
            StaffingRequest.Line line = lines.get(i);
            String at = "requirements[%d]".formatted(i);
            if (line.buildingId() != null && !buildings.contains(line.buildingId())) {
                throw badRequest("%s.buildingId: Haus nicht gefunden".formatted(at));
            }
            if (line.minFachkraft() > line.minTotal()) {
                throw badRequest("%s.minFachkraft: mehr Fachkräfte (%d) als Personen (%d)"
                        .formatted(at, line.minFachkraft(), line.minTotal()));
            }
            if (!seen.add(new Key(line.buildingId(), line.weekday(), line.category()))) {
                throw badRequest("%s: dieser Dienst steht für dieses Haus und diesen Wochentag schon in der Liste".formatted(at));
            }
        }

        List<StaffingDto> before = list(home);
        jdbc.update("DELETE FROM requirement WHERE home_id = ?", home);
        for (StaffingRequest.Line line : lines) {
            jdbc.update("""
                            INSERT INTO requirement (home_id, building_id, weekday, category, min_total, min_fachkraft)
                            VALUES (?, ?, ?, ?, ?, ?)""",
                    home, line.buildingId(), line.weekday(), line.category().name(), line.minTotal(), line.minFachkraft());
        }
        List<StaffingDto> after = list(home);
        if (!sameLines(before, after)) {
            audit.record("UPDATE", AUDIT_ENTITY, null, before, after);
        }
        return after;
    }

    private List<StaffingDto> list(UUID home) {
        return jdbc.query(SELECT, (rs, n) -> new StaffingDto(rs.getObject("id", UUID.class),
                rs.getObject("building_id", UUID.class), rs.getInt("weekday"),
                StaffingDto.StaffingShift.valueOf(rs.getString("category")), rs.getInt("min_total"),
                rs.getInt("min_fachkraft")), home);
    }

    /** Same content (ids are new on every save). */
    private static boolean sameLines(List<StaffingDto> a, List<StaffingDto> b) {
        return a.size() == b.size() && a.stream().map(StaffingService::content).toList()
                .equals(b.stream().map(StaffingService::content).toList());
    }

    private static List<Object> content(StaffingDto d) {
        return Arrays.asList(d.buildingId(), d.weekday(), d.category(), d.minTotal(), d.minFachkraft());
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
