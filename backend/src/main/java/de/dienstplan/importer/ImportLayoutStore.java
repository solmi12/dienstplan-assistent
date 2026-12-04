package de.dienstplan.importer;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import de.dienstplan.audit.AuditLog;
import tools.jackson.databind.ObjectMapper;

/**
 * Layouts the PDL showed for earlier imports (import of any layout, step C, table import_layout; plain SQL,
 * row-level security applies). Saved automatically on a successful import, tried on the next file when the app
 * cannot read it itself. Renaming and deleting come later.
 */
@Component
class ImportLayoutStore {

    static final int MAX_NAME = 200;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final AuditLog audit;

    ImportLayoutStore(JdbcTemplate jdbc, ObjectMapper json, AuditLog audit) {
        this.jdbc = jdbc;
        this.json = json;
        this.audit = audit;
    }

    /** A saved layout: the PDL sees its name. */
    record Saved(UUID id, String name, LayoutDto layout) {
    }

    /** Every saved layout of the home, most recently used first; ones that are no longer valid are left out. */
    List<Saved> all(UUID home) {
        return jdbc.query("""
                        SELECT id, name, layout::text FROM import_layout WHERE home_id = ?
                        ORDER BY last_used_at DESC, created_at DESC, id""",
                (rs, n) -> new Saved(rs.getObject("id", UUID.class), rs.getString("name"),
                        json.readValue(rs.getString("layout"), LayoutDto.class)), home)
                .stream().filter(saved -> saved.layout().problems().isEmpty()).toList();
    }

    /** The saved layout was used for an import. */
    void used(UUID id) {
        jdbc.update("UPDATE import_layout SET last_used_at = now() WHERE id = ?", id);
    }

    /**
     * Remembers the layout the PDL showed for a successful import (already checked). The same layout saved
     * before is only marked as used; a new one gets the default name "Aufbau aus <file>" (audit CREATE).
     *
     * @return the saved layout and whether it is new
     */
    Remembered remember(UUID home, LayoutDto shown, String fileName) {
        String layout = json.writeValueAsString(normalized(shown));
        List<Saved> existing = jdbc.query("SELECT id, name FROM import_layout WHERE home_id = ? AND layout = ?::jsonb",
                (rs, n) -> new Saved(rs.getObject("id", UUID.class), rs.getString("name"), null), home, layout);
        if (!existing.isEmpty()) {
            used(existing.getFirst().id());
            return new Remembered(existing.getFirst().id(), existing.getFirst().name(), false);
        }
        String name = defaultName(fileName, LocalDate.now());
        UUID id = jdbc.queryForObject("INSERT INTO import_layout (home_id, name, layout) VALUES (?, ?, ?::jsonb) RETURNING id",
                UUID.class, home, name, layout);
        audit.record("CREATE", "import_layout", id, null, Map.of("name", name, "layout", normalized(shown)));
        return new Remembered(id, name, true);
    }

    record Remembered(UUID id, String name, boolean created) {
    }

    /** The same layout written the same way ("c" = "C", spaces stripped), so it is saved once. */
    static LayoutDto normalized(LayoutDto shown) {
        return LayoutDto.of(shown.toLayout(shown.sheet(), null));
    }

    /** "Aufbau aus Dienstplan Januar.xlsx"; without a file name "Aufbau vom 03.12.2026". */
    static String defaultName(String fileName, LocalDate today) {
        String file = fileName == null ? "" : fileName.replaceAll(".*[/\\\\]", "").strip();
        String name = file.isEmpty()
                ? "Aufbau vom " + today.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))
                : "Aufbau aus " + file;
        return name.length() <= MAX_NAME ? name : name.substring(0, MAX_NAME);
    }
}
