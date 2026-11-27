package de.dienstplan.rulecheck;

import java.time.LocalDate;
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
import de.dienstplan.web.FieldProblemException;

/**
 * The staffing page (table requirement): per station and shift the minimum and "better" numbers of
 * Fachkräfte and Helfer. The PDL saves the whole list from a date on (like rule settings): the list
 * before it ends the day before, so old plans keep the numbers they were made with (user decision
 * 2026-11-27). Same date = that list is replaced; earlier than the latest change = 409. Before and
 * after go to the audit log. No default numbers: the PDL sets them.
 * <p>A change date is a valid_from, or a valid_to + 1 (an empty list saved from a date has no rows,
 * only the end of the list before marks it).
 */
@Service
class StaffingService {

    static final String AUDIT_ENTITY = "requirement";

    /** Stations by code (all-stations lines last), then shift. */
    private static final String SELECT = """
            SELECT r.id, r.building_id, r.category, r.min_fachkraft, r.min_helfer, r.ideal_fachkraft, r.ideal_helfer
            FROM requirement r LEFT JOIN building b ON b.id = r.building_id
            WHERE r.home_id = ? AND r.valid_from <= ? AND (r.valid_to IS NULL OR r.valid_to >= ?)
            ORDER BY b.code NULLS LAST,
                     array_position(ARRAY['FRUEH', 'SPAET', 'NACHT', 'GETEILT']::varchar[], r.category)""";

    private final JdbcTemplate jdbc;
    private final AuditLog audit;

    StaffingService(JdbcTemplate jdbc, AuditLog audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    /** Every change date of the home, oldest first. */
    private static final String CHANGES = """
            SELECT valid_from AS day FROM requirement WHERE home_id = ?
            UNION SELECT valid_to + 1 FROM requirement WHERE home_id = ? AND valid_to IS NOT NULL
            ORDER BY day""";

    @Transactional(readOnly = true)
    public StaffingListDto validOn(LocalDate day) {
        return TenantContext.currentHome().map(home -> validOn(home, day))
                .orElse(new StaffingListDto(null, null, List.of()));
    }

    @Transactional
    public StaffingListDto replace(StaffingRequest request) {
        UUID home = TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
        Set<UUID> stations = new HashSet<>(jdbc.queryForList("SELECT id FROM building WHERE home_id = ?", UUID.class, home));

        record Key(UUID station, StaffingDto.StaffingShift category) {
        }
        Set<Key> seen = new HashSet<>();
        List<StaffingRequest.Line> lines = request.requirements();
        for (int i = 0; i < lines.size(); i++) {
            StaffingRequest.Line line = lines.get(i);
            if (line.buildingId() != null && !stations.contains(line.buildingId())) {
                throw row(i, "buildingId", "Station nicht gefunden");
            }
            if (line.idealFachkraft() != null && line.idealFachkraft() < line.minFachkraft()) {
                throw row(i, "idealFachkraft", "Besser Fachkräfte (%d) darf nicht unter dem Minimum (%d) liegen"
                        .formatted(line.idealFachkraft(), line.minFachkraft()));
            }
            if (line.idealHelfer() != null && line.idealHelfer() < line.minHelfer()) {
                throw row(i, "idealHelfer", "Besser Helfer (%d) darf nicht unter dem Minimum (%d) liegen"
                        .formatted(line.idealHelfer(), line.minHelfer()));
            }
            if (!seen.add(new Key(line.buildingId(), line.category()))) {
                throw row(i, null, "Dieser Dienst steht für diese Station schon in der Liste");
            }
        }

        LocalDate from = request.validFrom();
        List<LocalDate> changes = changes(home);
        if (!changes.isEmpty() && from.isBefore(changes.getLast())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Es gibt schon eine Besetzung ab %s. Gültig ab darf nicht davor liegen.".formatted(german(changes.getLast())));
        }

        StaffingListDto before = validOn(home, from);
        jdbc.update("DELETE FROM requirement WHERE home_id = ? AND valid_from = ?", home, from);
        jdbc.update("UPDATE requirement SET valid_to = ? WHERE home_id = ? AND valid_from < ? AND (valid_to IS NULL OR valid_to >= ?)",
                from.minusDays(1), home, from, from);
        for (StaffingRequest.Line line : lines) {
            jdbc.update("""
                            INSERT INTO requirement (home_id, building_id, category, min_fachkraft, min_helfer,
                                                     ideal_fachkraft, ideal_helfer, valid_from)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?)""",
                    home, line.buildingId(), line.category().name(), line.minFachkraft(), line.minHelfer(),
                    line.idealFachkraft(), line.idealHelfer(), from);
        }
        StaffingListDto after = validOn(home, from);
        if (!sameLines(before.requirements(), after.requirements())) {
            audit.record("UPDATE", AUDIT_ENTITY, null, before, after);
        }
        return after;
    }

    private StaffingListDto validOn(UUID home, LocalDate day) {
        List<LocalDate> changes = changes(home);
        LocalDate validFrom = changes.stream().filter(d -> !d.isAfter(day)).reduce((a, b) -> b).orElse(null);
        LocalDate validTo = changes.stream().filter(d -> d.isAfter(day)).findFirst().map(d -> d.minusDays(1)).orElse(null);
        List<StaffingDto> lines = jdbc.query(SELECT, (rs, n) -> new StaffingDto(rs.getObject("id", UUID.class),
                rs.getObject("building_id", UUID.class), StaffingDto.StaffingShift.valueOf(rs.getString("category")),
                rs.getInt("min_fachkraft"), rs.getInt("min_helfer"),
                rs.getObject("ideal_fachkraft", Integer.class), rs.getObject("ideal_helfer", Integer.class)), home, day, day);
        return new StaffingListDto(validFrom, validTo, lines);
    }

    private List<LocalDate> changes(UUID home) {
        return jdbc.queryForList(CHANGES, LocalDate.class, home, home);
    }

    /** 01.12.2026 */
    private static String german(LocalDate date) {
        return "%02d.%02d.%d".formatted(date.getDayOfMonth(), date.getMonthValue(), date.getYear());
    }

    /** Same content (ids are new on every save). */
    private static boolean sameLines(List<StaffingDto> a, List<StaffingDto> b) {
        return a.stream().map(StaffingService::content).toList().equals(b.stream().map(StaffingService::content).toList());
    }

    private static List<Object> content(StaffingDto d) {
        return Arrays.asList(d.buildingId(), d.category(), d.minFachkraft(), d.minHelfer(), d.idealFachkraft(),
                d.idealHelfer());
    }

    private static FieldProblemException row(int index, String property, String message) {
        return FieldProblemException.inRow("Zeile", "requirements", index, property, message);
    }
}
