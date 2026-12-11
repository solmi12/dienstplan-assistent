package de.dienstplan.schedules;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.audit.AuditLog;
import de.dienstplan.balance.MonthBalanceService;
import de.dienstplan.schedules.ScheduleDtos.Balance;
import de.dienstplan.schedules.ScheduleDtos.Entry;
import de.dienstplan.schedules.ScheduleDtos.MonthPlan;
import de.dienstplan.schedules.ScheduleDtos.PersonPlan;
import de.dienstplan.schedules.ScheduleDtos.ScheduleSummary;
import de.dienstplan.tenant.TenantContext;
import de.dienstplan.web.FieldProblemException;
import de.dienstplan.web.FieldProblemsException;

/**
 * Month plans of the current home (plain SQL, row-level security applies). A month's plan is its latest
 * schedule with status CHOSEN (imported) or PLANNING (opened in the app before any import). The PDL edits
 * entries (source MANUAL; locked follows the code, as on import). The rule check never blocks saving: the
 * PDL sees violations afterwards and decides. Every change is written to the audit log.
 */
@Service
public class ScheduleService {

    private static final java.time.format.DateTimeFormatter DAY = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy");

    static final String AUDIT_ENTITY = "assignment";

    private final JdbcTemplate jdbc;
    private final AuditLog audit;
    private final MonthBalanceService balances;

    ScheduleService(JdbcTemplate jdbc, AuditLog audit, MonthBalanceService balances) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.balances = balances;
    }

    /** Newest month first. */
    @Transactional(readOnly = true)
    public List<ScheduleSummary> list() {
        UUID home = home();
        return jdbc.query("""
                SELECT s.id, s.month, s.status, s.created_at,
                       (SELECT count(DISTINCT employee_id) FROM (
                            SELECT employee_id FROM assignment a WHERE a.schedule_id = s.id
                            UNION SELECT employee_id FROM month_balance b WHERE b.home_id = s.home_id AND b.month = s.month) p) AS people,
                       (SELECT count(*) FROM assignment a WHERE a.schedule_id = s.id) AS entries
                FROM schedule s WHERE s.home_id = ? AND s.status IN ('CHOSEN', 'PLANNING')
                ORDER BY s.month DESC, s.created_at DESC""",
                (rs, n) -> new ScheduleSummary(rs.getObject("id", UUID.class),
                        YearMonth.from(rs.getObject("month", LocalDate.class)).toString(), rs.getString("status"),
                        rs.getObject("created_at", OffsetDateTime.class), rs.getInt("people"), rs.getInt("entries")), home);
    }

    /** The month's plan. */
    @Transactional(readOnly = true)
    public MonthPlan month(YearMonth month) {
        UUID home = home();
        UUID schedule = scheduleOf(home, month).orElseThrow(() -> noPlan(month));
        String status = jdbc.queryForObject("SELECT status FROM schedule WHERE id = ?", String.class, schedule);
        List<LocalDate> days = month.atDay(1).datesUntil(month.atEndOfMonth().plusDays(1)).toList();
        return new MonthPlan(schedule, month.toString(), status, days, people(home, schedule, month, null, "PLANNING".equals(status)));
    }

    /**
     * A suggestion of the planner (status SUGGESTION, variant 1-3) shaped like the month's plan: the same people
     * as the plan (a PLANNING month: everyone active in it), with the suggestion's entries; balance as stored for
     * the month (Ist and Saldo are the plan's, not the suggestion's). 404 if there is no such suggestion.
     */
    @Transactional(readOnly = true)
    public MonthPlan suggestion(YearMonth month, int variant) {
        UUID home = home();
        UUID plan = scheduleOf(home, month).orElseThrow(() -> noPlan(month));
        String planStatus = jdbc.queryForObject("SELECT status FROM schedule WHERE id = ?", String.class, plan);
        UUID suggestion = jdbc.query("""
                        SELECT id FROM schedule WHERE home_id = ? AND month = ? AND status = 'SUGGESTION' AND variant = ?
                        ORDER BY created_at DESC LIMIT 1""", (rs, n) -> rs.getObject("id", UUID.class), home, month.atDay(1), variant)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Für %s gibt es keinen Vorschlag %d".formatted(EntryChanges.monthName(month), variant)));
        List<LocalDate> days = month.atDay(1).datesUntil(month.atEndOfMonth().plusDays(1)).toList();
        return new MonthPlan(suggestion, month.toString(), "SUGGESTION", days,
                people(home, suggestion, month, null, "PLANNING".equals(planStatus)));
    }

    /** An empty plan (status PLANNING) for a month without one, e.g. to enter Urlaub before the import. */
    @Transactional
    public MonthPlan create(YearMonth month) {
        UUID home = home();
        // the unique index decides when two requests race (V16): the loser inserts nothing and gets the 409
        UUID id = jdbc.query("""
                        INSERT INTO schedule (home_id, month, status) VALUES (?, ?, 'PLANNING')
                        ON CONFLICT (home_id, month) WHERE status IN ('CHOSEN', 'PLANNING') DO NOTHING RETURNING id""",
                (rs, n) -> rs.getObject("id", UUID.class), home, month.atDay(1)).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Für %s gibt es schon einen Plan".formatted(EntryChanges.monthName(month))));
        audit.record("CREATE", "schedule", id, null, Map.of("month", month.toString(), "status", "PLANNING"));
        return month(month);
    }

    /** Sets one code on some days of one person (or clears them). Returns that person's row of the month. */
    @Transactional
    public PersonPlan setEntries(YearMonth month, EntriesRequest request) {
        UUID home = home();
        UUID schedule = scheduleOf(home, month).orElseThrow(() -> noPlan(month));

        record Person(String name, LocalDate activeFrom, LocalDate activeUntil, UUID homeBuilding) {
        }
        Person person = jdbc.query("SELECT name, active_from, active_until, home_building_id FROM employee WHERE home_id = ? AND id = ?",
                        (rs, n) -> new Person(rs.getString("name"), rs.getObject("active_from", LocalDate.class),
                                rs.getObject("active_until", LocalDate.class), rs.getObject("home_building_id", UUID.class)),
                        home, request.employeeId()).stream().findFirst()
                .orElseThrow(() -> new FieldProblemException("employeeId", "Mitarbeiter nicht gefunden"));

        record CodeRow(EntryChanges.Version version, boolean locked, boolean care) {
        }
        Map<UUID, CodeRow> versions = new LinkedHashMap<>();
        EntryChanges.Version chosen = null;
        if (request.shiftCodeId() != null) {
            String code = jdbc.query("SELECT code FROM shift_code WHERE home_id = ? AND id = ?", (rs, n) -> rs.getString("code"),
                    home, request.shiftCodeId()).stream().findFirst()
                    .orElseThrow(() -> new FieldProblemException("shiftCodeId", "Dienst nicht gefunden"));
            jdbc.query("""
                    SELECT id, code, valid_from, valid_to, active, locked, counts_for_care FROM shift_code
                    WHERE home_id = ? AND code = ? ORDER BY valid_from""", rs -> {
                EntryChanges.Version v = new EntryChanges.Version(rs.getObject("id", UUID.class), rs.getString("code"),
                        rs.getObject("valid_from", LocalDate.class), rs.getObject("valid_to", LocalDate.class),
                        rs.getBoolean("active"));
                versions.put(v.id(), new CodeRow(v, rs.getBoolean("locked"), rs.getBoolean("counts_for_care")));
            }, home, code);
            chosen = versions.get(request.shiftCodeId()).version();
        }

        if (request.buildingId() != null) {
            Boolean active = jdbc.query("SELECT active FROM building WHERE home_id = ? AND id = ?", (rs, n) -> rs.getBoolean("active"),
                    home, request.buildingId()).stream().findFirst()
                    .orElseThrow(() -> new FieldProblemException("buildingId", "Station nicht gefunden"));
            if (!active) {
                throw new FieldProblemException("buildingId", "Station ist deaktiviert");
            }
        }

        EntryChanges.Result result = EntryChanges.plan(month, request.dates(), chosen,
                versions.values().stream().map(CodeRow::version).toList());
        if (!result.problems().isEmpty()) {
            throw new FieldProblemsException(result.problems().stream()
                    .map(p -> new FieldProblemsException.Problem("dates[%d]".formatted(p.index()), p.message())).toList());
        }

        // a code only between "Aktiv ab" and "Aktiv bis" (user decision 2026-11-30); clearing is always allowed
        if (request.shiftCodeId() != null) {
            List<FieldProblemsException.Problem> outside = new ArrayList<>();
            for (int i = 0; i < request.dates().size(); i++) {
                LocalDate day = request.dates().get(i);
                if (day.isBefore(person.activeFrom())) {
                    outside.add(new FieldProblemsException.Problem("dates[%d]".formatted(i), "%s ist am %s noch nicht aktiv (Aktiv ab %s)"
                            .formatted(person.name(), day.format(DAY), person.activeFrom().format(DAY))));
                } else if (person.activeUntil() != null && day.isAfter(person.activeUntil())) {
                    outside.add(new FieldProblemsException.Problem("dates[%d]".formatted(i), "%s ist am %s nicht mehr aktiv (Aktiv bis %s)"
                            .formatted(person.name(), day.format(DAY), person.activeUntil().format(DAY))));
                }
            }
            if (!outside.isEmpty()) {
                throw new FieldProblemsException(outside);
            }
        }

        List<LocalDate> days = result.changes().stream().map(EntryChanges.Change::date).toList();
        List<Map<String, Object>> before = entriesOn(schedule, request.employeeId(), days);
        for (EntryChanges.Change change : result.changes()) {
            if (change.version() == null) {
                // clearing a day removes its marks too (V23, coordinator choice)
                jdbc.update("DELETE FROM assignment WHERE schedule_id = ? AND employee_id = ? AND date = ?",
                        schedule, request.employeeId(), change.date());
                continue;
            }
            CodeRow code = versions.get(change.version().id());
            jdbc.update("DELETE FROM assignment WHERE schedule_id = ? AND employee_id = ? AND date = ? AND mark AND shift_code_id = ?",
                    schedule, request.employeeId(), change.date(), change.version().id());
            UUID station = request.buildingId() != null ? request.buildingId() : code.care() ? person.homeBuilding() : null;
            jdbc.update("""
                    INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, building_id, locked, source)
                    VALUES (?, ?, ?, ?, ?, ?, ?, 'MANUAL')
                    ON CONFLICT (schedule_id, employee_id, date) WHERE NOT mark DO UPDATE
                    SET shift_code_id = EXCLUDED.shift_code_id, building_id = EXCLUDED.building_id,
                        locked = EXCLUDED.locked, source = 'MANUAL'""",
                    home, schedule, request.employeeId(), change.date(), change.version().id(), station, code.locked());
        }
        List<Map<String, Object>> after = entriesOn(schedule, request.employeeId(), days);
        if (!before.equals(after)) {
            audit.record("UPDATE", AUDIT_ENTITY, schedule,
                    Map.of("month", month.toString(), "employeeId", request.employeeId(), "entries", before),
                    Map.of("month", month.toString(), "employeeId", request.employeeId(), "entries", after));
        }
        return people(home, schedule, month, request.employeeId(), false).stream().findFirst().orElseThrow();
    }

    /** The plan the app works with for a month: latest CHOSEN or PLANNING schedule. */
    private Optional<UUID> scheduleOf(UUID home, YearMonth month) {
        return jdbc.query("""
                        SELECT id FROM schedule WHERE home_id = ? AND month = ? AND status IN ('CHOSEN', 'PLANNING')
                        ORDER BY created_at DESC LIMIT 1""", (rs, n) -> rs.getObject("id", UUID.class), home, month.atDay(1))
                .stream().findFirst();
    }

    /** For the audit log: date, code, station, locked, source of each entry on these days. */
    private List<Map<String, Object>> entriesOn(UUID schedule, UUID employee, List<LocalDate> days) {
        if (days.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                SELECT a.date, c.code, b.code AS station, a.locked, a.source, a.mark
                FROM assignment a JOIN shift_code c ON c.id = a.shift_code_id LEFT JOIN building b ON b.id = a.building_id
                WHERE a.schedule_id = ? AND a.employee_id = ? AND a.date = ANY (?) ORDER BY a.date, a.mark, c.code""", (rs, n) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", rs.getObject("date", LocalDate.class).toString());
            m.put("code", rs.getString("code"));
            m.put("station", rs.getString("station"));
            m.put("locked", rs.getBoolean("locked"));
            m.put("source", rs.getString("source"));
            if (rs.getBoolean("mark")) {
                m.put("mark", true);
            }
            return m;
        }, schedule, employee, days.stream().map(java.sql.Date::valueOf).toArray(java.sql.Date[]::new));
    }

    /**
     * People of the month: everyone with an entry or a balance, by name; with {@code allActive} (a PLANNING month,
     * user decision: the PDL finds anyone and enters Urlaub/WF) also everyone active on at least one day of the
     * month ("Aktiv ab"/"Aktiv bis"), entries [] and balance null. With
     * {@code onlyEmployee}: just that person, even without entries (e.g. after clearing their last day).
     */
    private List<PersonPlan> people(UUID home, UUID schedule, YearMonth month, UUID onlyEmployee, boolean allActive) {
        return withCalculatedBalance(month, read(home, schedule, month, onlyEmployee, allActive));
    }

    /**
     * People without a balance read from the import get one calculated by the app (MonthBalanceService): Soll and
     * Saldo VM as far as known, Ist = paid hours of their entries in this schedule.
     */
    private List<PersonPlan> withCalculatedBalance(YearMonth month, List<PersonPlan> people) {
        List<UUID> missing = people.stream().filter(p -> p.balance() == null).map(PersonPlan::employeeId).toList();
        if (missing.isEmpty()) {
            return people;
        }
        Map<UUID, MonthBalanceService.Start> start = balances.start(month, missing);
        return people.stream().map(p -> {
            if (p.balance() != null) {
                return p;
            }
            BigDecimal ist = p.entries().stream().filter(e -> e.hours() != null)
                    .map(e -> new BigDecimal(e.hours())).reduce(BigDecimal.ZERO, BigDecimal::add);
            MonthBalanceService.Start s = start.get(p.employeeId());
            BigDecimal saldo = s.soll() == null || s.saldoVm() == null ? null : s.saldoVm().add(ist).subtract(s.soll());
            return new PersonPlan(p.employeeId(), p.name(), p.group(), p.homeStationCode(), p.active(), p.activeFrom(),
                    p.activeUntil(), new Balance(s.soll(), s.saldoVm(), ist, saldo, true), p.entries());
        }).toList();
    }

    private List<PersonPlan> read(UUID home, UUID schedule, YearMonth month, UUID onlyEmployee, boolean allActive) {
        LocalDate first = month.atDay(1);
        Map<UUID, List<Entry>> entries = new LinkedHashMap<>();
        jdbc.query("""
                SELECT a.id, a.employee_id, a.date, a.shift_code_id, a.locked, a.mark, c.code, c.label, c.category,
                       c.start_time, c.end_time, c.start_time_2, c.end_time_2, c.hours::text AS hours, b.code AS station
                FROM assignment a JOIN shift_code c ON c.id = a.shift_code_id LEFT JOIN building b ON b.id = a.building_id
                WHERE a.schedule_id = ? ORDER BY a.date, a.mark, c.code""", rs -> {
            entries.computeIfAbsent(rs.getObject("employee_id", UUID.class), id -> new ArrayList<>()).add(new Entry(
                    rs.getObject("id", UUID.class), rs.getObject("date", LocalDate.class),
                    rs.getObject("shift_code_id", UUID.class), rs.getString("code"), rs.getString("label"),
                    rs.getString("category"), time(rs.getObject("start_time", LocalTime.class)),
                    time(rs.getObject("end_time", LocalTime.class)), time(rs.getObject("start_time_2", LocalTime.class)),
                    time(rs.getObject("end_time_2", LocalTime.class)), rs.getString("hours"), rs.getString("station"),
                    rs.getBoolean("locked"), rs.getBoolean("mark")));
        }, schedule);

        return jdbc.query("""
                SELECT e.id, e.name, e.staff_group, e.active_from, e.active_until, b.code AS station,
                       m.soll_hours, m.saldo_vm, m.ist_hours, m.saldo, m.id IS NOT NULL AS has_balance
                FROM employee e LEFT JOIN building b ON b.id = e.home_building_id
                LEFT JOIN month_balance m ON m.employee_id = e.id AND m.month = ?
                WHERE e.home_id = ?
                  AND (CAST(? AS uuid) IS NULL AND (m.id IS NOT NULL
                                                    OR (? AND e.active_from <= ? AND (e.active_until IS NULL OR e.active_until >= ?))
                                                    OR EXISTS (SELECT 1 FROM assignment a WHERE a.schedule_id = ? AND a.employee_id = e.id))
                       OR e.id = CAST(? AS uuid))
                ORDER BY e.name""", (rs, n) -> {
            UUID id = rs.getObject("id", UUID.class);
            Balance balance = rs.getBoolean("has_balance") ? new Balance(rs.getBigDecimal("soll_hours"),
                    rs.getBigDecimal("saldo_vm"), rs.getBigDecimal("ist_hours"), rs.getBigDecimal("saldo")) : null;
            LocalDate from = rs.getObject("active_from", LocalDate.class);
            LocalDate until = rs.getObject("active_until", LocalDate.class);
            LocalDate today = LocalDate.now();
            boolean activeToday = !today.isBefore(from) && (until == null || !today.isAfter(until));
            return new PersonPlan(id, rs.getString("name"), rs.getString("staff_group"), rs.getString("station"),
                    activeToday, from, until, balance, entries.getOrDefault(id, List.of()));
        }, first, home, onlyEmployee, allActive, month.atEndOfMonth(), first, schedule, onlyEmployee);
    }

    private static ResponseStatusException noPlan(YearMonth month) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND,
                "Für %s gibt es keinen Plan".formatted(EntryChanges.monthName(month)));
    }

    private static String time(LocalTime t) {
        return t == null ? null : t.toString();
    }

    private static UUID home() {
        return TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
    }
}
