package de.dienstplan.replacement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.replacement.ReplacementResponse.CandidateDto;
import de.dienstplan.replacement.ReplacementResponse.ExcludedDto;
import de.dienstplan.replacement.ReplacementResponse.ReasonDto;
import de.dienstplan.replacement.ReplacementResponse.Shift;
import de.dienstplan.rulecheck.HomeRules;
import de.dienstplan.rulecheck.RuleCheckService;
import de.dienstplan.rules.Assignment;
import de.dienstplan.rules.Category;
import de.dienstplan.rules.Employee;
import de.dienstplan.rules.Plan;
import de.dienstplan.rules.ShiftCode;
import de.dienstplan.rules.TimeRange;
import de.dienstplan.tenant.TenantContext;
import de.dienstplan.web.FieldProblemException;

/**
 * Loads the month's plan (latest CHOSEN or PLANNING schedule of the month), the home's rules (valid on the 1st of
 * the month), balances and "lieber" (plain SQL, row-level security applies) and runs {@link ReplacementFinder}.
 */
@Service
class ReplacementService {

    /** A saved entry: its id and the station code, for the response. */
    private record Saved(UUID id, String station) {
    }

    private final JdbcTemplate jdbc;
    private final RuleCheckService rules;
    private final ReplacementFinder finder = new ReplacementFinder();

    ReplacementService(JdbcTemplate jdbc, RuleCheckService rules) {
        this.jdbc = jdbc;
        this.rules = rules;
    }

    @Transactional(readOnly = true)
    public ReplacementResponse find(ReplacementRequest request) {
        UUID home = TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
        Integer known = jdbc.queryForObject("SELECT count(*) FROM employee WHERE home_id = ? AND id = ?", Integer.class,
                home, request.absentEmployeeId());
        if (known == null || known == 0) {
            throw new FieldProblemException("absentEmployeeId", "Mitarbeiter nicht gefunden");
        }

        Map<YearMonth, Set<LocalDate>> byMonth = new TreeMap<>();
        Map<YearMonth, UUID> schedules = new HashMap<>();
        for (int i = 0; i < request.dates().size(); i++) {
            LocalDate day = request.dates().get(i);
            int index = i;
            YearMonth month = YearMonth.from(day);
            if (!schedules.containsKey(month)) {
                UUID schedule = jdbc.query("""
                                SELECT id FROM schedule WHERE home_id = ? AND month = ? AND status IN ('CHOSEN', 'PLANNING')
                                ORDER BY created_at DESC LIMIT 1""", (rs, n) -> rs.getObject("id", UUID.class),
                        home, month.atDay(1)).stream().findFirst()
                        .orElseThrow(() -> FieldProblemException.inRow("Tag", "dates", index, null,
                                "Für %s gibt es keinen Plan".formatted(ReplacementFinder.month(month))));
                schedules.put(month, schedule);
            }
            byMonth.computeIfAbsent(month, m -> new HashSet<>()).add(day);
        }

        List<ReplacementResponse.DayResult> results = new ArrayList<>();
        byMonth.forEach((month, days) -> results.addAll(month(home, month, schedules.get(month), request.absentEmployeeId(), days)));
        return new ReplacementResponse(results);
    }

    private List<ReplacementResponse.DayResult> month(UUID home, YearMonth month, UUID schedule, UUID absentId,
                                                      Set<LocalDate> days) {
        HomeRules homeRules = rules.homeRules(month.atDay(1));
        Map<UUID, Employee> employees = homeRules.employees();

        Map<List<Object>, Saved> saved = new HashMap<>();
        List<Assignment> entries = new ArrayList<>();
        jdbc.query("""
                SELECT a.id, a.employee_id, a.date, a.shift_code_id, a.building_id, a.mark, b.code AS station
                FROM assignment a LEFT JOIN building b ON b.id = a.building_id
                WHERE a.schedule_id = ?""", rs -> {
            Employee e = employees.get(rs.getObject("employee_id", UUID.class));
            ShiftCode code = homeRules.codes().get(rs.getObject("shift_code_id", UUID.class));
            LocalDate date = rs.getObject("date", LocalDate.class);
            entries.add(new Assignment(e, date, code, rs.getObject("building_id", UUID.class)));
            if (!rs.getBoolean("mark")) {   // the day's entry, not a mark next to it (V23)
                saved.put(List.of(e.id(), date), new Saved(rs.getObject("id", UUID.class), rs.getString("station")));
            }
        }, schedule);

        // per day the finder keeps only those active that day ("Aktiv ab"/"Aktiv bis")
        List<Employee> candidates = employees.values().stream()
                .filter(e -> !e.id().equals(absentId)).toList();

        Map<UUID, BigDecimal> saldo = new HashMap<>();
        jdbc.query("SELECT employee_id, saldo FROM month_balance WHERE home_id = ? AND month = ?",
                rs -> { saldo.put(rs.getObject("employee_id", UUID.class), rs.getBigDecimal("saldo")); }, home, month.atDay(1));
        Map<UUID, Set<Category>> likes = new HashMap<>();
        jdbc.query("SELECT employee_id, value FROM preference WHERE home_id = ? AND type = 'LIKES'", rs -> {
            likes.put(rs.getObject("employee_id", UUID.class), Arrays.stream(rs.getString("value").split(","))
                    .map(Category::valueOf).collect(Collectors.toCollection(() -> EnumSet.noneOf(Category.class))));
        }, home);

        Plan plan = new Plan(month.atDay(1), month.atEndOfMonth(), homeRules.buildings(),
                entries.stream().map(Assignment::employee).distinct().toList(), entries);
        List<ReplacementFinder.DayResult> found = finder.find(new ReplacementFinder.Input(plan, employees.get(absentId), days,
                candidates, homeRules.settings(), homeRules.weights()::weightOf, saldo, likes));

        return found.stream().map(d -> new ReplacementResponse.DayResult(d.date(),
                d.shift() == null ? null : shift(d.shift(), saved.get(List.of(absentId, d.date()))),
                d.note(),
                d.candidates().stream().map(c -> new CandidateDto(c.employee().id(), c.employee().name(),
                        c.employee().qualification() == null ? null : c.employee().qualification().name(), c.rank(),
                        c.penalty(), c.newSaldo(), c.fillsStaffing(), c.lastResort(),
                        c.reasons().stream().map(r -> new ReasonDto(r.kind().name(), r.text())).toList())).toList(),
                d.excluded().stream().map(x -> new ExcludedDto(x.employee().id(), x.employee().name(), x.reasons())).toList()))
                .toList();
    }

    /** @param saved the absent person's saved entry that day (id, station code) */
    private static Shift shift(Assignment a, Saved saved) {
        ShiftCode code = a.code();
        List<TimeRange> times = code.times();
        TimeRange first = times.isEmpty() ? null : times.getFirst();
        TimeRange second = times.size() > 1 ? times.get(1) : null;
        return new Shift(saved == null ? null : saved.id(), code.code(), code.label(), code.category().name(),
                first == null ? null : first.start().toString(), first == null ? null : first.end().toString(),
                second == null ? null : second.start().toString(), second == null ? null : second.end().toString(),
                code.hours(), saved == null ? null : saved.station());
    }
}
