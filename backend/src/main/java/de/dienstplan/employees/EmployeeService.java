package de.dienstplan.employees;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.audit.AuditLog;
import de.dienstplan.employees.ContractRequest.Period;
import de.dienstplan.employees.EmployeeDto.ContractDto;
import de.dienstplan.rules.QualificationGroup;
import de.dienstplan.tenant.TenantContext;
import de.dienstplan.web.FieldProblemException;

/**
 * Public API of the module: the current home's employees and their contracts, and the PDL's changes.
 * Plain SQL (tables employee and contract, Flyway V1 + V5). Every change is written to the audit log
 * in the same transaction.
 */
@Service
public class EmployeeService {

    static final String AUDIT_ENTITY = "employee";

    private static final String EMPLOYEE_COLUMNS = "id, name, title, staff_group, home_building_id, active";


    private final JdbcTemplate jdbc;
    private final AuditLog audit;

    EmployeeService(JdbcTemplate jdbc, AuditLog audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    /** Employees of the current home, sorted by name. Inactive ones only if asked. */
    @Transactional(readOnly = true)
    public List<EmployeeDto> list(boolean includeInactive) {
        return TenantContext.currentHome().map(home -> {
            Map<UUID, ContractDto> contracts = currentContracts(home, null);
            Map<UUID, List<UUID>> others = otherBuildings(home, null);
            return jdbc.query("SELECT " + EMPLOYEE_COLUMNS + " FROM employee WHERE home_id = ?"
                                    + (includeInactive ? "" : " AND active") + " ORDER BY name",
                            (rs, n) -> employee(rs, contracts::get, others), home);
        }).orElse(List.of());
    }

    @Transactional
    public EmployeeDto create(EmployeeRequest request) {
        UUID home = home();
        checkBuilding(home, request.homeBuildingId());
        checkOtherBuildings(home, request.otherBuildingIds());
        if (request.contract() != null) {
            checkHours(request.contract());
        }
        UUID id = jdbc.queryForObject("""
                        INSERT INTO employee (home_id, name, title, staff_group, home_building_id)
                        VALUES (?, ?, ?, ?, ?) RETURNING id""", UUID.class,
                home, request.name().strip(), blankToNull(request.title()), groupName(request.group()),
                request.homeBuildingId());
        if (request.contract() != null) {
            insertContract(home, id, request.contract());
        }
        if (request.otherBuildingIds() != null) {
            saveOtherBuildings(home, id, request.homeBuildingId(), request.otherBuildingIds());
        }
        EmployeeDto after = find(id);
        audit.record("CREATE", AUDIT_ENTITY, id, null, after);
        return after;
    }

    /**
     * Name, title, group, home station and (if given) the other stations. The contract is changed with
     * {@link #addContract}.
     */
    @Transactional
    public EmployeeDto update(UUID id, EmployeeRequest request) {
        UUID home = home();
        EmployeeDto before = find(id);
        if (request.contract() != null) {
            throw badRequest("Vertrag bitte über \"Neuer Vertrag\" ändern (ab einem Datum)");
        }
        checkBuilding(home, request.homeBuildingId());
        checkOtherBuildings(home, request.otherBuildingIds());
        jdbc.update("UPDATE employee SET name = ?, title = ?, staff_group = ?, home_building_id = ? WHERE id = ?",
                request.name().strip(), blankToNull(request.title()), groupName(request.group()),
                request.homeBuildingId(), id);
        List<UUID> others = request.otherBuildingIds() != null ? request.otherBuildingIds() : before.otherBuildingIds();
        saveOtherBuildings(home, id, request.homeBuildingId(), others);
        EmployeeDto after = find(id);
        audit.record("UPDATE", AUDIT_ENTITY, id, before, after);
        return after;
    }

    /**
     * A new contract from a date. The previous one ends the day before, so old months keep the old hours.
     * The new start must be after the start of the previous contract.
     */
    @Transactional
    public EmployeeDto addContract(UUID id, ContractRequest request) {
        UUID home = home();
        EmployeeDto before = find(id);
        checkHours(request);
        List<LatestContract> latest = jdbc.query("""
                        SELECT id, valid_from, valid_to FROM contract WHERE employee_id = ?
                        ORDER BY valid_from DESC LIMIT 1""",
                (rs, n) -> new LatestContract(rs.getObject("id", UUID.class), rs.getObject("valid_from", LocalDate.class),
                        rs.getObject("valid_to", LocalDate.class)), id);
        if (!latest.isEmpty()) {
            LatestContract previous = latest.getFirst();
            if (!request.validFrom().isAfter(previous.validFrom())) {
                throw badRequest("Gültig ab muss nach %s liegen (Beginn des bisherigen Vertrags)"
                        .formatted(previous.validFrom()));
            }
            LocalDate dayBefore = request.validFrom().minusDays(1);
            if (previous.validTo() == null || previous.validTo().isAfter(dayBefore)) {
                jdbc.update("UPDATE contract SET valid_to = ? WHERE id = ?", dayBefore, previous.id());
            }
        }
        insertContract(home, id, request);
        EmployeeDto after = find(id);
        audit.record("NEW_CONTRACT", AUDIT_ENTITY, id, before, after);
        return after;
    }

    /** Hidden from planning, kept in old plans. No hard delete: people appear in past plans. */
    @Transactional
    public EmployeeDto deactivate(UUID id) {
        return setActive(id, false, "DEACTIVATE");
    }

    @Transactional
    public EmployeeDto activate(UUID id) {
        return setActive(id, true, "ACTIVATE");
    }

    // ---- helpers ----

    private record LatestContract(UUID id, LocalDate validFrom, LocalDate validTo) {
    }

    private record ContractRow(UUID employeeId, ContractDto dto) {
    }

    private EmployeeDto setActive(UUID id, boolean active, String action) {
        EmployeeDto before = find(id);
        jdbc.update("UPDATE employee SET active = ? WHERE id = ?", active, id);
        EmployeeDto after = find(id);
        audit.record(action, AUDIT_ENTITY, id, before, after);
        return after;
    }

    private void insertContract(UUID home, UUID employeeId, ContractRequest c) {
        jdbc.update("""
                        INSERT INTO contract (home_id, employee_id, name, hours, period, valid_from)
                        VALUES (?, ?, ?, ?::numeric, ?, ?)""",
                home, employeeId, c.name().strip(), c.hours(), c.period().name(), c.validFrom());
    }

    /** Row-level security hides other homes' employees, so they are simply "not found". */
    private EmployeeDto find(UUID id) {
        UUID home = home();
        Map<UUID, ContractDto> contracts = currentContracts(home, id);
        Map<UUID, List<UUID>> others = otherBuildings(home, id);
        return jdbc.query("SELECT " + EMPLOYEE_COLUMNS + " FROM employee WHERE home_id = ? AND id = ?",
                        (rs, n) -> employee(rs, contracts::get, others), home, id)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Mitarbeiter nicht gefunden"));
    }

    /**
     * Per employee: the contract valid today, or else the next one that starts later.
     *
     * @param onlyEmployee one employee, or null for all of the home
     */
    private Map<UUID, ContractDto> currentContracts(UUID home, UUID onlyEmployee) {
        return jdbc.query("""
                                SELECT DISTINCT ON (employee_id)
                                       id, employee_id, name, hours::text AS hours, period, valid_from, valid_to
                                FROM contract
                                WHERE home_id = ? AND (?::uuid IS NULL OR employee_id = ?::uuid)
                                  AND (valid_to IS NULL OR valid_to >= ?)
                                ORDER BY employee_id, valid_from""",
                        EmployeeService::contract, home, onlyEmployee, onlyEmployee, LocalDate.now())
                .stream().collect(Collectors.toMap(ContractRow::employeeId, ContractRow::dto));
    }

    private static EmployeeDto employee(ResultSet rs, Function<UUID, ContractDto> contractOf,
                                        Map<UUID, List<UUID>> otherBuildings) throws SQLException {
        UUID id = rs.getObject("id", UUID.class);
        String group = rs.getString("staff_group");
        return EmployeeDto.of(id, rs.getString("name"), rs.getString("title"),
                group == null ? null : QualificationGroup.valueOf(group),
                rs.getObject("home_building_id", UUID.class), otherBuildings.getOrDefault(id, List.of()),
                rs.getBoolean("active"), contractOf.apply(id));
    }

    /**
     * Per employee: the stations they also work in (table employee_building), sorted by station code.
     *
     * @param onlyEmployee one employee, or null for all of the home
     */
    private Map<UUID, List<UUID>> otherBuildings(UUID home, UUID onlyEmployee) {
        Map<UUID, List<UUID>> result = new HashMap<>();
        jdbc.query("""
                        SELECT eb.employee_id, eb.building_id FROM employee_building eb
                        JOIN building b ON b.id = eb.building_id
                        WHERE eb.home_id = ? AND (?::uuid IS NULL OR eb.employee_id = ?::uuid)
                        ORDER BY b.code""", rs -> {
            result.computeIfAbsent(rs.getObject("employee_id", UUID.class), e -> new ArrayList<>())
                    .add(rs.getObject("building_id", UUID.class));
        }, home, onlyEmployee, onlyEmployee);
        return result;
    }

    /** Replaces the other stations; the home station is not stored twice. */
    private void saveOtherBuildings(UUID home, UUID employeeId, UUID homeBuildingId, List<UUID> others) {
        jdbc.update("DELETE FROM employee_building WHERE employee_id = ?", employeeId);
        others.stream().distinct().filter(b -> !b.equals(homeBuildingId)).forEach(b -> jdbc.update(
                "INSERT INTO employee_building (home_id, employee_id, building_id) VALUES (?, ?, ?)", home, employeeId, b));
    }

    private void checkOtherBuildings(UUID home, List<UUID> others) {
        if (others == null) {
            return;
        }
        for (int i = 0; i < others.size(); i++) {
            UUID b = others.get(i);
            if (b == null || !Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM building WHERE home_id = ? AND id = ?)", Boolean.class, home, b))) {
                throw new FieldProblemException("otherBuildingIds[%d]".formatted(i), "Station nicht gefunden");
            }
        }
    }

    private static ContractRow contract(ResultSet rs, int rowNum) throws SQLException {
        return new ContractRow(rs.getObject("employee_id", UUID.class), new ContractDto(
                rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("hours"),
                Period.valueOf(rs.getString("period")), rs.getObject("valid_from", LocalDate.class),
                rs.getObject("valid_to", LocalDate.class)));
    }

    private void checkBuilding(UUID home, UUID buildingId) {
        if (buildingId != null && !Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM building WHERE home_id = ? AND id = ?)", Boolean.class, home, buildingId))) {
            throw new FieldProblemException("homeBuildingId", "Station nicht gefunden");
        }
    }

    private static void checkHours(ContractRequest c) {
        if (new BigDecimal(c.hours()).signum() <= 0) {
            throw badRequest("Stunden müssen größer als 0 sein");
        }
    }

    private static String groupName(QualificationGroup group) {
        return group == null ? null : group.name();
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    private UUID home() {
        return TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
