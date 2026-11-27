package de.dienstplan.rulecheck;

import java.time.LocalDate;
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

import de.dienstplan.rules.Assignment;
import de.dienstplan.rules.Employee;
import de.dienstplan.rules.ShiftCode;
import de.dienstplan.tenant.TenantContext;

/**
 * Reads every imported month (the latest CHOSEN schedule per month) and runs {@link ImportSuggestions}.
 * Read-only: the PDL confirms a suggestion through PUT /api/staffing-requirements or PUT /api/rule-settings.
 */
@Service
class ImportSuggestionService {

    /** Staffing for the whole home (buildingId always null), lines in the shape of a PUT line. */
    record StaffingSuggestionDto(List<String> months, List<StaffingRequestLine> requirements) {
    }

    record StaffingRequestLine(UUID buildingId, String category, int minFachkraft, int minHelfer, int idealFachkraft,
                               int idealHelfer) {
    }

    /** @param minShifts null = no care shifts imported yet */
    record MinShiftsSuggestionDto(List<String> months, Integer minShifts) {
    }

    private final JdbcTemplate jdbc;
    private final RuleCheckService rules;
    private final RuleSettingsRepository settings;

    ImportSuggestionService(JdbcTemplate jdbc, RuleCheckService rules, RuleSettingsRepository settings) {
        this.jdbc = jdbc;
        this.rules = rules;
        this.settings = settings;
    }

    @Transactional(readOnly = true)
    public StaffingSuggestionDto staffing() {
        List<ImportSuggestions.Month> months = months();
        return new StaffingSuggestionDto(names(months), ImportSuggestions.staffing(months).stream()
                .map(s -> new StaffingRequestLine(null, s.category().name(), s.minFachkraft(), s.minHelfer(),
                        s.idealFachkraft(), s.idealHelfer())).toList());
    }

    @Transactional(readOnly = true)
    public MinShiftsSuggestionDto minShifts() {
        List<ImportSuggestions.Month> months = months();
        return new MinShiftsSuggestionDto(names(months), ImportSuggestions.minShifts(months));
    }

    private static List<String> names(List<ImportSuggestions.Month> months) {
        return months.stream().map(m -> m.month().toString()).toList();
    }

    /** Oldest month first. Groups and codes as saved now; the Azubi switch as valid on each month's 1st. */
    private List<ImportSuggestions.Month> months() {
        UUID home = TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
        Map<LocalDate, UUID> schedules = new LinkedHashMap<>();
        jdbc.query("""
                SELECT DISTINCT ON (month) month, id FROM schedule
                WHERE home_id = ? AND status = 'CHOSEN' ORDER BY month, created_at DESC""",
                rs -> { schedules.put(rs.getObject("month", LocalDate.class), rs.getObject("id", UUID.class)); }, home);
        if (schedules.isEmpty()) {
            return List.of();
        }
        HomeRules homeRules = rules.homeRules(LocalDate.now());
        Map<UUID, Employee> employees = homeRules.employees();
        Map<UUID, ShiftCode> codes = homeRules.codes();

        List<ImportSuggestions.Month> result = new ArrayList<>();
        schedules.forEach((first, schedule) -> {
            List<Assignment> entries = jdbc.query(
                    "SELECT employee_id, date, shift_code_id, building_id FROM assignment WHERE schedule_id = ?",
                    (rs, n) -> new Assignment(employees.get(rs.getObject("employee_id", UUID.class)),
                            rs.getObject("date", LocalDate.class), codes.get(rs.getObject("shift_code_id", UUID.class)),
                            rs.getObject("building_id", UUID.class)), schedule);
            result.add(new ImportSuggestions.Month(YearMonth.from(first), entries,
                    settings.validOn(home, first).azubiCountsAsHelfer()));
        });
        return result;
    }
}
