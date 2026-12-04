package de.dienstplan.importer;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.audit.AuditLog;
import tools.jackson.databind.ObjectMapper;

/**
 * Layouts the PDL showed for earlier imports (import of any layout, step C, table import_layout; plain SQL,
 * row-level security applies). Saved automatically on a successful import, tried on the next file when the app
 * cannot read it itself. The PDL lists, renames and deletes them (GET/PUT/DELETE /api/import-layouts).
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

    /**
     * A saved layout as the PDL manages it.
     *
     * @param valid false = no longer a complete layout (rules changed since it was saved): never tried, can be deleted
     */
    record Listed(UUID id, String name, LayoutDto layout, boolean valid, Instant createdAt, Instant lastUsedAt) {
    }

    /** Every saved layout of the home, most recently used first, also the ones no longer valid. */
    List<Listed> list(UUID home) {
        return jdbc.query("""
                        SELECT id, name, layout::text, created_at, last_used_at FROM import_layout WHERE home_id = ?
                        ORDER BY last_used_at DESC, created_at DESC, id""",
                (rs, n) -> {
                    LayoutDto layout = json.readValue(rs.getString("layout"), LayoutDto.class);
                    return new Listed(rs.getObject("id", UUID.class), rs.getString("name"), layout,
                            layout.problems().isEmpty(), rs.getTimestamp("created_at").toInstant(),
                            rs.getTimestamp("last_used_at").toInstant());
                }, home);
    }

    /** New name (already checked: not blank, at most {@link #MAX_NAME}); 404 if the home has no such layout. */
    @Transactional
    Listed rename(UUID home, UUID id, String name) {
        Listed before = find(home, id);
        String stripped = name.strip();
        if (!stripped.equals(before.name())) {
            jdbc.update("UPDATE import_layout SET name = ? WHERE id = ? AND home_id = ?", stripped, id, home);
            audit.record("UPDATE", "import_layout", id, Map.of("name", before.name()), Map.of("name", stripped));
        }
        return find(home, id);
    }

    /** Deletes it: the next file of that kind is asked again. Imports read with it stay as they are. 404 if none. */
    @Transactional
    void delete(UUID home, UUID id) {
        Listed before = find(home, id);
        jdbc.update("DELETE FROM import_layout WHERE id = ? AND home_id = ?", id, home);
        audit.record("DELETE", "import_layout", id, Map.of("name", before.name(), "layout", before.layout()), null);
    }

    private Listed find(UUID home, UUID id) {
        return list(home).stream().filter(l -> l.id().equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Gespeicherter Aufbau nicht gefunden"));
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
