package de.dienstplan.schedules;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.schedules.ScheduleDtos.Balance;
import de.dienstplan.schedules.ScheduleDtos.Entry;
import de.dienstplan.schedules.ScheduleDtos.MonthPlan;
import de.dienstplan.schedules.ScheduleDtos.PersonPlan;
import de.dienstplan.schedules.ScheduleDtos.ScheduleSummary;
import de.dienstplan.tenant.TenantContext;

/** Reads saved plans of the current home (plain SQL, row-level security applies). */
@Service
public class ScheduleService {

    private static final List<String> MONTH_NAMES = List.of("Januar", "Februar", "März", "April", "Mai", "Juni",
            "Juli", "August", "September", "Oktober", "November", "Dezember");

    private final JdbcTemplate jdbc;

    ScheduleService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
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
                FROM schedule s WHERE s.home_id = ? AND s.status = 'CHOSEN'
                ORDER BY s.month DESC, s.created_at DESC""",
                (rs, n) -> new ScheduleSummary(rs.getObject("id", UUID.class),
                        YearMonth.from(rs.getObject("month", LocalDate.class)).toString(), rs.getString("status"),
                        rs.getObject("created_at", OffsetDateTime.class), rs.getInt("people"), rs.getInt("entries")), home);
    }

    /** The month's chosen (imported) plan. */
    @Transactional(readOnly = true)
    public MonthPlan month(YearMonth month) {
        UUID home = home();
        LocalDate first = month.atDay(1);
        UUID schedule = jdbc.query("""
                        SELECT id FROM schedule WHERE home_id = ? AND month = ? AND status = 'CHOSEN'
                        ORDER BY created_at DESC LIMIT 1""", (rs, n) -> rs.getObject("id", UUID.class), home, first)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Für %s %d gibt es keinen Plan".formatted(MONTH_NAMES.get(month.getMonthValue() - 1), month.getYear())));

        Map<UUID, List<Entry>> entries = new LinkedHashMap<>();
        jdbc.query("""
                SELECT a.id, a.employee_id, a.date, a.shift_code_id, a.locked, c.code, c.label, c.category,
                       c.start_time, c.end_time, c.start_time_2, c.end_time_2, c.hours::text AS hours, b.code AS station
                FROM assignment a JOIN shift_code c ON c.id = a.shift_code_id LEFT JOIN building b ON b.id = a.building_id
                WHERE a.schedule_id = ? ORDER BY a.date, c.code""", rs -> {
            entries.computeIfAbsent(rs.getObject("employee_id", UUID.class), id -> new ArrayList<>()).add(new Entry(
                    rs.getObject("id", UUID.class), rs.getObject("date", LocalDate.class),
                    rs.getObject("shift_code_id", UUID.class), rs.getString("code"), rs.getString("label"),
                    rs.getString("category"), time(rs.getObject("start_time", LocalTime.class)),
                    time(rs.getObject("end_time", LocalTime.class)), time(rs.getObject("start_time_2", LocalTime.class)),
                    time(rs.getObject("end_time_2", LocalTime.class)), rs.getString("hours"), rs.getString("station"),
                    rs.getBoolean("locked")));
        }, schedule);

        List<PersonPlan> people = jdbc.query("""
                SELECT e.id, e.name, e.staff_group, e.active, b.code AS station,
                       m.soll_hours, m.saldo_vm, m.ist_hours, m.saldo, m.id IS NOT NULL AS has_balance
                FROM employee e LEFT JOIN building b ON b.id = e.home_building_id
                LEFT JOIN month_balance m ON m.employee_id = e.id AND m.month = ?
                WHERE e.home_id = ?
                  AND (m.id IS NOT NULL OR EXISTS (SELECT 1 FROM assignment a WHERE a.schedule_id = ? AND a.employee_id = e.id))
                ORDER BY e.name""", (rs, n) -> {
            UUID id = rs.getObject("id", UUID.class);
            Balance balance = rs.getBoolean("has_balance") ? new Balance(rs.getBigDecimal("soll_hours"),
                    rs.getBigDecimal("saldo_vm"), rs.getBigDecimal("ist_hours"), rs.getBigDecimal("saldo")) : null;
            return new PersonPlan(id, rs.getString("name"), rs.getString("staff_group"), rs.getString("station"),
                    rs.getBoolean("active"), balance, entries.getOrDefault(id, List.of()));
        }, first, home, schedule);

        List<LocalDate> days = first.datesUntil(month.atEndOfMonth().plusDays(1)).toList();
        return new MonthPlan(schedule, month.toString(), days, people);
    }

    private static String time(LocalTime t) {
        return t == null ? null : t.toString();
    }

    private static UUID home() {
        return TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
    }
}
