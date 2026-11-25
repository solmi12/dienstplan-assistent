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
 * The staffing page (table requirement): per station and shift the minimum and "better" numbers of
 * Fachkräfte and Helfer. The PDL saves the whole list at once; it replaces the old one in one
 * transaction, with before and after in the audit log. No default numbers: the PDL sets them.
 */
@Service
class StaffingService {

    static final String AUDIT_ENTITY = "requirement";

    /** Stations by code (all-stations lines last), then shift. */
    private static final String SELECT = """
            SELECT r.id, r.building_id, r.category, r.min_fachkraft, r.min_helfer, r.ideal_fachkraft, r.ideal_helfer
            FROM requirement r LEFT JOIN building b ON b.id = r.building_id
            WHERE r.home_id = ?
            ORDER BY b.code NULLS LAST,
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
        Set<UUID> stations = new HashSet<>(jdbc.queryForList("SELECT id FROM building WHERE home_id = ?", UUID.class, home));

        record Key(UUID station, StaffingDto.StaffingShift category) {
        }
        Set<Key> seen = new HashSet<>();
        List<StaffingRequest.Line> lines = request.requirements();
        for (int i = 0; i < lines.size(); i++) {
            StaffingRequest.Line line = lines.get(i);
            String at = "requirements[%d]".formatted(i);
            if (line.buildingId() != null && !stations.contains(line.buildingId())) {
                throw badRequest("%s.buildingId: Station nicht gefunden".formatted(at));
            }
            if (line.idealFachkraft() != null && line.idealFachkraft() < line.minFachkraft()) {
                throw badRequest("%s.idealFachkraft: besser (%d) darf nicht unter dem Minimum (%d) liegen"
                        .formatted(at, line.idealFachkraft(), line.minFachkraft()));
            }
            if (line.idealHelfer() != null && line.idealHelfer() < line.minHelfer()) {
                throw badRequest("%s.idealHelfer: besser (%d) darf nicht unter dem Minimum (%d) liegen"
                        .formatted(at, line.idealHelfer(), line.minHelfer()));
            }
            if (!seen.add(new Key(line.buildingId(), line.category()))) {
                throw badRequest("%s: dieser Dienst steht für diese Station schon in der Liste".formatted(at));
            }
        }

        List<StaffingDto> before = list(home);
        jdbc.update("DELETE FROM requirement WHERE home_id = ?", home);
        for (StaffingRequest.Line line : lines) {
            jdbc.update("""
                            INSERT INTO requirement (home_id, building_id, category, min_fachkraft, min_helfer,
                                                     ideal_fachkraft, ideal_helfer)
                            VALUES (?, ?, ?, ?, ?, ?, ?)""",
                    home, line.buildingId(), line.category().name(), line.minFachkraft(), line.minHelfer(),
                    line.idealFachkraft(), line.idealHelfer());
        }
        List<StaffingDto> after = list(home);
        if (!sameLines(before, after)) {
            audit.record("UPDATE", AUDIT_ENTITY, null, before, after);
        }
        return after;
    }

    private List<StaffingDto> list(UUID home) {
        return jdbc.query(SELECT, (rs, n) -> new StaffingDto(rs.getObject("id", UUID.class),
                rs.getObject("building_id", UUID.class), StaffingDto.StaffingShift.valueOf(rs.getString("category")),
                rs.getInt("min_fachkraft"), rs.getInt("min_helfer"),
                rs.getObject("ideal_fachkraft", Integer.class), rs.getObject("ideal_helfer", Integer.class)), home);
    }

    /** Same content (ids are new on every save). */
    private static boolean sameLines(List<StaffingDto> a, List<StaffingDto> b) {
        return a.stream().map(StaffingService::content).toList().equals(b.stream().map(StaffingService::content).toList());
    }

    private static List<Object> content(StaffingDto d) {
        return Arrays.asList(d.buildingId(), d.category(), d.minFachkraft(), d.minHelfer(), d.idealFachkraft(),
                d.idealHelfer());
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
