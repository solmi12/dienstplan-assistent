package de.dienstplan.rulecheck;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.balance.MonthBalanceService;
import de.dienstplan.rules.Assignment;
import de.dienstplan.rules.HoursTarget;
import de.dienstplan.rules.RuleSettings;
import de.dienstplan.rules.Building;
import de.dienstplan.rules.CanOnly;
import de.dienstplan.rules.Category;
import de.dienstplan.rules.Employee;
import de.dienstplan.rules.Plan;
import de.dienstplan.rules.Requirement;
import de.dienstplan.rules.StaffCount;
import de.dienstplan.rules.StaffingLevel;
import de.dienstplan.rules.QualificationGroup;
import de.dienstplan.rules.RuleChecker;
import de.dienstplan.rules.ShiftCode;
import de.dienstplan.rules.Strength;
import de.dienstplan.rules.TimeRange;
import de.dienstplan.rules.Violation;
import de.dienstplan.tenant.TenantContext;
import de.dienstplan.web.FieldProblemException;

/**
 * Loads what the rules need for the current home (plain SQL, row-level security applies) and runs
 * {@link RuleChecker}. A home has a few dozen people and codes, so everything is loaded at once.
 */
@Service
public class RuleCheckService {

    private final JdbcTemplate jdbc;
    private final RuleSettingsRepository settings;
    private final RuleChecker checker = new RuleChecker();

    private final MonthBalanceService balances;

    RuleCheckService(JdbcTemplate jdbc, RuleSettingsRepository settings, MonthBalanceService balances) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.balances = balances;
    }

    @Transactional(readOnly = true)
    public RuleCheckResponse check(RuleCheckRequest request) {
        UUID home = TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
        if (request.to().isBefore(request.from())) {
            throw new FieldProblemException("to", "Bis (%s) liegt vor Von (%s)".formatted(german(request.to()), german(request.from())));
        }

        Plan plan = plan(home, request);
        RuleSettings valid = settings.validOn(home, request.from());
        if (wholeMonth(request.from(), request.to()) && valid.sollDeviation() != null) {
            valid = valid.withHoursTargets(targets(YearMonth.from(request.from()), plan.employees().stream().map(Employee::id).toList()));
        }
        List<Violation> violations = checker.check(plan, valid);
        return new RuleCheckResponse(
                (int) violations.stream().filter(v -> v.strength() == Strength.HARD).count(),
                (int) violations.stream().filter(v -> v.strength() == Strength.SOFT).count(),
                violations.stream().map(v -> new RuleCheckResponse.ViolationDto(v.rule(), v.strength().name(),
                        v.date(), v.employeeId(), v.buildingId(), v.message(), v.hint())).toList());
    }

    /** The request as the rules' plan model; unknown people, codes or stations = 400 at that entry. */
    private Plan plan(UUID home, RuleCheckRequest request) {
        List<Building> buildings = buildings(home);
        Set<UUID> buildingIds = buildings.stream().map(Building::id).collect(Collectors.toSet());
        Map<UUID, Employee> employees = employees(home);
        Map<UUID, ShiftCode> codes = shiftCodes(home);

        List<Assignment> assignments = new ArrayList<>();
        Map<UUID, Employee> planned = new HashMap<>();
        for (int i = 0; i < request.assignments().size(); i++) {
            RuleCheckRequest.Entry e = request.assignments().get(i);
            if (e.date().isBefore(request.from()) || e.date().isAfter(request.to())) {
                throw entry(i, "date", "%s liegt nicht zwischen %s und %s".formatted(
                        german(e.date()), german(request.from()), german(request.to())));
            }
            Employee employee = employees.get(e.employeeId());
            if (employee == null) {
                throw entry(i, "employeeId", "Mitarbeiter nicht gefunden");
            }
            ShiftCode code = codes.get(e.shiftCodeId());
            if (code == null) {
                throw entry(i, "shiftCodeId", "Dienst nicht gefunden");
            }
            if (e.buildingId() != null && !buildingIds.contains(e.buildingId())) {
                throw entry(i, "buildingId", "Station nicht gefunden");
            }
            planned.put(employee.id(), employee);
            assignments.add(new Assignment(employee, e.date(), code, e.buildingId()));
        }

        Plan plan = new Plan(request.from(), request.to(), buildings, List.copyOf(planned.values()), assignments);
        return plan;
    }

    /**
     * The plan's counter row: per day and staffing line (valid on {@code from}) the Fachkräfte and Helfer planned,
     * counted like the staffing rules (StaffCount, StaffingLevel). No lines = the PDL set no staffing yet.
     */
    @Transactional(readOnly = true)
    public StaffingCountResponse staffingCount(RuleCheckRequest request) {
        UUID home = TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
        if (request.to().isBefore(request.from())) {
            throw new FieldProblemException("to", "Bis (%s) liegt vor Von (%s)".formatted(german(request.to()), german(request.from())));
        }
        Plan plan = plan(home, request);
        RuleSettings valid = settings.validOn(home, request.from());
        Map<UUID, String> codes = plan.buildings().stream().collect(Collectors.toMap(Building::id, Building::code));
        List<Requirement> requirements = valid.requirements().stream()
                .sorted(java.util.Comparator.comparing((Requirement r) -> r.buildingId() == null ? "" : codes.getOrDefault(r.buildingId(), "?"))
                        .thenComparing(Requirement::category))
                .toList();
        List<StaffingCountResponse.Line> lines = requirements.stream().map(r -> new StaffingCountResponse.Line(
                r.buildingId(), r.buildingId() == null ? null : codes.get(r.buildingId()), r.category().name(),
                r.minFachkraft(), r.minHelfer(), r.idealFachkraft(), r.idealHelfer())).toList();
        List<StaffingCountResponse.Day> days = plan.days().map(day -> new StaffingCountResponse.Day(day,
                requirements.stream().map(r -> {
                    StaffingLevel level = StaffingLevel.of(
                            StaffCount.of(plan.assignments(), day, r.category(), r.buildingId(), valid.azubiCountsAsHelfer()), r);
                    return new StaffingCountResponse.Count(level.fachkraft(), level.helfer(), level.status().name());
                }).toList())).toList();
        return new StaffingCountResponse(lines, days);
    }

    /**
     * The current home's employees, codes, stations, settings and weights valid on {@code day}, for
     * modules that run the rules themselves (Ersatz finden).
     */
    @Transactional(readOnly = true)
    public HomeRules homeRules(LocalDate day) {
        UUID home = TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
        return new HomeRules(buildings(home), employees(home), shiftCodes(home), settings.validOn(home, day),
                settings.weightsValidOn(home, day));
    }

    /**
     * Like {@link #homeRules(LocalDate)} on the month's 1st, plus Soll and Saldo VM of every employee active in the
     * month (HOURS_NEAR_SOLL), when the PDL set the allowed deviation. For the planner.
     */
    @Transactional(readOnly = true)
    public HomeRules homeRules(YearMonth month) {
        HomeRules rules = homeRules(month.atDay(1));
        if (rules.settings().sollDeviation() == null) {
            return rules;
        }
        List<UUID> active = rules.employees().values().stream()
                .filter(e -> month.atDay(1).datesUntil(month.atEndOfMonth().plusDays(1)).anyMatch(e::isActiveOn))
                .map(Employee::id).toList();
        return new HomeRules(rules.buildings(), rules.employees(), rules.codes(),
                rules.settings().withHoursTargets(targets(month, active)), rules.weights());
    }

    private Map<UUID, HoursTarget> targets(YearMonth month, java.util.Collection<UUID> employees) {
        Map<UUID, HoursTarget> targets = new HashMap<>();
        balances.start(month, employees).forEach((id, s) -> targets.put(id, new HoursTarget(month, s.soll(), s.saldoVm())));
        return targets;
    }

    /**
     * The shift kinds each person likes ("lieber", type LIKES), only rows the PDL confirmed (unconfirmed ones are
     * suggestions). For the planner; the rule check never reports "lieber".
     */
    @Transactional(readOnly = true)
    public Map<UUID, Set<Category>> confirmedLikes() {
        UUID home = TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
        Map<UUID, Set<Category>> likes = new HashMap<>();
        jdbc.query("SELECT employee_id, value FROM preference WHERE home_id = ? AND type = 'LIKES' AND confirmed", rs -> {
            likes.put(rs.getObject("employee_id", UUID.class), Arrays.stream(rs.getString("value").split(","))
                    .map(Category::valueOf).collect(Collectors.toCollection(() -> EnumSet.noneOf(Category.class))));
        }, home);
        return likes;
    }

    private static boolean wholeMonth(LocalDate from, LocalDate to) {
        return from.getDayOfMonth() == 1 && to.equals(YearMonth.from(from).atEndOfMonth());
    }

    private List<Building> buildings(UUID home) {
        return jdbc.query("SELECT id, code, name FROM building WHERE home_id = ? ORDER BY code",
                (rs, n) -> new Building(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name")), home);
    }

    /** All employees of the home (inactive too: an old plan may still name them). */
    private Map<UUID, Employee> employees(UUID home) {
        Map<UUID, Set<UUID>> buildingsOf = new HashMap<>();
        jdbc.query("SELECT employee_id, building_id FROM employee_building WHERE home_id = ?", rs -> {
            buildingsOf.computeIfAbsent(rs.getObject("employee_id", UUID.class), id -> new HashSet<>())
                    .add(rs.getObject("building_id", UUID.class));
        }, home);
        Map<UUID, CanOnly> canOnly = new HashMap<>();
        jdbc.query("SELECT employee_id, value, confirmed FROM preference WHERE home_id = ? AND type = 'ONLY'", rs -> {
            Set<Category> shifts = Arrays.stream(rs.getString("value").split(","))
                    .map(Category::valueOf).collect(Collectors.toCollection(() -> EnumSet.noneOf(Category.class)));
            canOnly.put(rs.getObject("employee_id", UUID.class), new CanOnly(shifts, rs.getBoolean("confirmed")));
        }, home);

        Map<UUID, Employee> result = new HashMap<>();
        jdbc.query("SELECT id, name, staff_group, home_building_id, active_from, active_until FROM employee WHERE home_id = ?", rs -> {
            UUID id = rs.getObject("id", UUID.class);
            UUID homeBuilding = rs.getObject("home_building_id", UUID.class);
            Set<UUID> mayWorkIn = new HashSet<>(buildingsOf.getOrDefault(id, Set.of()));
            if (homeBuilding != null) {
                mayWorkIn.add(homeBuilding);
            }
            String group = rs.getString("staff_group");
            result.put(id, new Employee(id, rs.getString("name"),
                    group == null ? null : QualificationGroup.valueOf(group), homeBuilding, mayWorkIn, canOnly.get(id),
                    rs.getObject("active_from", LocalDate.class), rs.getObject("active_until", LocalDate.class)));
        }, home);
        return result;
    }

    /** Every version of every code (also retired ones): the plan names the exact version by id. */
    private Map<UUID, ShiftCode> shiftCodes(UUID home) {
        Map<UUID, ShiftCode> result = new HashMap<>();
        jdbc.query("""
                SELECT id, code, label, category, start_time, end_time, start_time_2, end_time_2, hours,
                       counts_for_care, allowed_qualifications, locked, blocks_day
                FROM shift_code WHERE home_id = ?""", rs -> {
            result.put(rs.getObject("id", UUID.class), new ShiftCode(rs.getString("code"), rs.getString("label"),
                    Category.valueOf(rs.getString("category")), times(rs), rs.getBigDecimal("hours"),
                    rs.getBoolean("counts_for_care"), groups(rs.getArray("allowed_qualifications")),
                    rs.getBoolean("locked"), rs.getBoolean("blocks_day")));
        }, home);
        return result;
    }

    private static List<TimeRange> times(ResultSet rs) throws SQLException {
        List<TimeRange> times = new ArrayList<>();
        LocalTime start = rs.getObject("start_time", LocalTime.class);
        if (start != null) {
            times.add(new TimeRange(start, rs.getObject("end_time", LocalTime.class)));
        }
        LocalTime start2 = rs.getObject("start_time_2", LocalTime.class);
        if (start2 != null) {
            times.add(new TimeRange(start2, rs.getObject("end_time_2", LocalTime.class)));
        }
        return times;
    }

    /** null = "who may work it" not set yet. */
    private static Set<QualificationGroup> groups(Array array) throws SQLException {
        if (array == null) {
            return null;
        }
        return Arrays.stream((String[]) array.getArray()).map(QualificationGroup::valueOf)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(QualificationGroup.class)));
    }

    private static FieldProblemException entry(int index, String property, String message) {
        return FieldProblemException.inRow("Eintrag", "assignments", index, property, message);
    }

    /** 17.12.2026 */
    private static String german(LocalDate date) {
        return "%02d.%02d.%d".formatted(date.getDayOfMonth(), date.getMonthValue(), date.getYear());
    }
}
