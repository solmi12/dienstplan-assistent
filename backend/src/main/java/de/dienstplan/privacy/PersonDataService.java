package de.dienstplan.privacy;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.audit.AuditLog;
import de.dienstplan.tenant.TenantContext;
import tools.jackson.databind.ObjectMapper;

/**
 * Data export for one employee (GDPR Art. 15, "Auskunft"): master data, contracts, stations, "kann nur"/"lieber",
 * personal rules, every plan entry (plans and suggestions), monthly balances, logins linked to the person and the
 * change log entries about the person. Nothing is left out on purpose: whatever row names the person is listed.
 */
@Service
public class PersonDataService {

    static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private final JdbcTemplate jdbc;
    private final AuditLog audit;
    private final ObjectMapper json;

    PersonDataService(JdbcTemplate jdbc, AuditLog audit, ObjectMapper json) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.json = json;
    }

    @Transactional
    public Map<String, Object> export(UUID employeeId) {
        UUID home = TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Kein Haus zugeordnet"));
        List<Map<String, Object>> person = jdbc.queryForList("""
                SELECT e.id, e.name, e.title, e.staff_group AS "group", e.active_from::text AS "activeFrom",
                       e.active_until::text AS "activeUntil", b.code AS "homeStationCode", b.name AS "homeStation"
                FROM employee e LEFT JOIN building b ON b.id = e.home_building_id
                WHERE e.home_id = ? AND e.id = ?""", home, employeeId);
        if (person.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Mitarbeiter/in nicht gefunden");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("about", "Datenauskunft nach Art. 15 DSGVO: alle Daten, die der Dienstplan-Assistent zu dieser"
                + " Person speichert. Keine Gesundheitsdaten; Abwesenheiten nur als Code aus der Legende.");
        result.put("createdAt", OffsetDateTime.now(BERLIN).withNano(0).toString());
        result.put("home", jdbc.queryForObject("SELECT name FROM home WHERE id = ?", String.class, home));
        result.put("person", person.getFirst());
        result.put("otherStations", jdbc.queryForList("""
                SELECT b.code, b.name FROM employee_building eb JOIN building b ON b.id = eb.building_id
                WHERE eb.home_id = ? AND eb.employee_id = ? ORDER BY b.code""", home, employeeId));
        result.put("contracts", jdbc.queryForList("""
                SELECT name, hours, period, valid_from::text AS "validFrom", valid_to::text AS "validTo"
                FROM contract WHERE home_id = ? AND employee_id = ? ORDER BY valid_from""", home, employeeId));
        result.put("shiftPreferences", jdbc.queryForList("""
                SELECT CASE type WHEN 'ONLY' THEN 'kann nur' ELSE 'lieber' END AS kind, value AS shifts, confirmed
                FROM preference WHERE home_id = ? AND employee_id = ? ORDER BY type""", home, employeeId));
        result.put("personalRules", withJson(jdbc.queryForList("""
                SELECT template, params::text AS params, strength, weight, valid_from::text AS "validFrom", valid_to::text AS "validTo"
                FROM template_rule WHERE home_id = ? AND employee_id = ? ORDER BY valid_from, template""",
                home, employeeId), "params"));
        result.put("planEntries", jdbc.queryForList("""
                SELECT a.date::text AS date, c.code, c.label, b.code AS station, a.source, a.locked,
                       CASE s.status WHEN 'SUGGESTION' THEN 'Vorschlag ' || s.variant ELSE 'Plan' END AS plan
                FROM assignment a
                JOIN schedule s ON s.id = a.schedule_id
                JOIN shift_code c ON c.id = a.shift_code_id
                LEFT JOIN building b ON b.id = a.building_id
                WHERE a.home_id = ? AND a.employee_id = ?
                ORDER BY a.date, s.status, s.variant""", home, employeeId));
        result.put("monthlyBalances", jdbc.queryForList("""
                SELECT to_char(month, 'YYYY-MM') AS month, soll_hours AS soll, saldo_vm AS "saldoVm",
                       ist_hours AS ist, saldo
                FROM month_balance WHERE home_id = ? AND employee_id = ? ORDER BY month""", home, employeeId));
        result.put("logins", jdbc.queryForList("""
                SELECT keycloak_id AS "userId", role, to_char(created_at AT TIME ZONE 'Europe/Berlin', 'YYYY-MM-DD"T"HH24:MI:SS') AS "createdAt"
                FROM app_user WHERE home_id = ? AND employee_id = ? ORDER BY created_at""", home, employeeId));
        String id = employeeId.toString();
        result.put("changeLog", withJson(jdbc.queryForList("""
                SELECT to_char(at AT TIME ZONE 'Europe/Berlin', 'YYYY-MM-DD"T"HH24:MI:SS') AS at, action, entity,
                       before::text AS before, after::text AS after FROM audit_log
                WHERE home_id = ? AND (entity_id = ?::uuid OR before->>'employeeId' = ? OR after->>'employeeId' = ?)
                ORDER BY at""", home, id, id, id), "before", "after"));
        audit.record("EXPORT", "employee", employeeId, null, Map.of("kind", "Datenauskunft"));
        return result;
    }

    /** jsonb columns are read as text and handed out as JSON, not as a string. */
    private List<Map<String, Object>> withJson(List<Map<String, Object>> rows, String... columns) {
        for (Map<String, Object> row : rows) {
            for (String column : columns) {
                if (row.get(column) instanceof String text) {
                    row.put(column, json.readTree(text));
                }
            }
        }
        return rows;
    }
}
