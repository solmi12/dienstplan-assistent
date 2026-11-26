package de.dienstplan.rulecheck;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import de.dienstplan.rules.Category;
import de.dienstplan.rules.Strength;
import de.dienstplan.rules.TemplateRule;

/** Table template_rule. Params are built and read in SQL (jsonb), see V10. */
@Repository
class TemplateRuleRepository {

    /** One version of a rule. */
    record Row(UUID id, UUID seriesId, RuleTemplate template, UUID employeeId, Integer count, List<DayOfWeek> weekdays,
               TemplateRuleDtos.Shift after, TemplateRuleDtos.Shift next, Strength strength, Integer weight,
               LocalDate validFrom, LocalDate validTo) {
    }

    private static final String COLUMNS = """
            id, series_id, template, employee_id, (params->>'count')::int AS count,
            ARRAY(SELECT jsonb_array_elements_text(params->'weekdays')) AS weekdays,
            params->>'after' AS after, params->>'next' AS next, strength, weight, valid_from, valid_to""";

    private static final String PARAMS = """
            jsonb_strip_nulls(jsonb_build_object('count', ?::int, 'weekdays', to_jsonb(string_to_array(?, ',')),
                                                 'after', ?::text, 'next', ?::text))""";

    private final JdbcTemplate jdbc;

    TemplateRuleRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Every rule valid on {@code day}, one version per rule; per template the rules for everybody first. */
    List<Row> validOn(UUID home, LocalDate day) {
        return jdbc.query("SELECT " + COLUMNS + " " + """
                        FROM template_rule
                        WHERE home_id = ? AND valid_from <= ? AND (valid_to IS NULL OR valid_to >= ?)
                        ORDER BY template, employee_id IS NOT NULL, valid_from, id""",
                TemplateRuleRepository::row, home, day, day);
    }

    /** The newest version of a rule (also a future one). */
    Optional<Row> latest(UUID home, UUID seriesId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM template_rule WHERE home_id = ? AND series_id = ? "
                        + "ORDER BY valid_from DESC LIMIT 1", TemplateRuleRepository::row, home, seriesId)
                .stream().findFirst();
    }

    /** The version valid on {@code day}, if any. */
    Optional<Row> versionOn(UUID home, UUID seriesId, LocalDate day) {
        return jdbc.query("SELECT " + COLUMNS + " " + """
                        FROM template_rule WHERE home_id = ? AND series_id = ?
                          AND valid_from <= ? AND (valid_to IS NULL OR valid_to >= ?)""",
                TemplateRuleRepository::row, home, seriesId, day, day).stream().findFirst();
    }

    void insert(UUID home, UUID seriesId, TemplateRuleDtos.RuleRequest r) {
        jdbc.update("INSERT INTO template_rule (home_id, series_id, template, employee_id, params, strength, weight, valid_from) "
                        + "VALUES (?, ?, ?, ?, " + PARAMS + ", ?, ?, ?)",
                home, seriesId, r.template().name(), r.employeeId(), count(r), weekdays(r), name(r.after()),
                name(r.next()), r.strength().name(), weight(r), r.validFrom());
    }

    void update(UUID id, TemplateRuleDtos.RuleRequest r) {
        jdbc.update("UPDATE template_rule SET employee_id = ?, params = " + PARAMS + ", strength = ?, weight = ? WHERE id = ?",
                r.employeeId(), count(r), weekdays(r), name(r.after()), name(r.next()), r.strength().name(), weight(r), id);
    }

    void endOn(UUID id, LocalDate lastDay) {
        jdbc.update("UPDATE template_rule SET valid_to = ? WHERE id = ?", lastDay, id);
    }

    /** For the rules module. */
    static TemplateRule toRule(Row row) {
        UUID id = row.seriesId();
        return switch (row.template()) {
            case MAX_DAYS_IN_ROW -> new TemplateRule.MaxDaysInRow(id, row.employeeId(), row.strength(), row.count());
            case MAX_NIGHTS_IN_ROW -> new TemplateRule.MaxNightsInRow(id, row.employeeId(), row.strength(), row.count());
            case MAX_WEEKENDS_PER_MONTH -> new TemplateRule.MaxWeekendsPerMonth(id, row.employeeId(), row.strength(), row.count());
            case FREE_DAYS_AFTER_NIGHTS -> new TemplateRule.FreeDaysAfterNights(id, row.employeeId(), row.strength(), row.count());
            case NEVER_ON_WEEKDAYS -> new TemplateRule.NeverOnWeekdays(id, row.employeeId(), row.strength(),
                    EnumSet.copyOf(row.weekdays()));
            case NOT_NEXT_DAY -> new TemplateRule.NotNextDay(id, row.employeeId(), row.strength(),
                    Category.valueOf(row.after().name()), Category.valueOf(row.next().name()));
        };
    }

    // ---- helpers ----

    private static Integer count(TemplateRuleDtos.RuleRequest r) {
        return r.template().param == RuleTemplate.Param.COUNT ? r.count() : null;
    }

    /** "MONDAY,WEDNESDAY" or null. */
    private static String weekdays(TemplateRuleDtos.RuleRequest r) {
        if (r.template().param != RuleTemplate.Param.WEEKDAYS || r.weekdays() == null || r.weekdays().isEmpty()) {
            return null;
        }
        return r.weekdays().stream().distinct().sorted().map(DayOfWeek::name).collect(Collectors.joining(","));
    }

    private static Integer weight(TemplateRuleDtos.RuleRequest r) {
        return r.strength() == Strength.SOFT ? r.weight() : null;
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }

    private static Row row(ResultSet rs, int n) throws SQLException {
        Array weekdays = rs.getArray("weekdays");
        String after = rs.getString("after");
        String next = rs.getString("next");
        return new Row(rs.getObject("id", UUID.class), rs.getObject("series_id", UUID.class),
                RuleTemplate.valueOf(rs.getString("template")), rs.getObject("employee_id", UUID.class),
                rs.getObject("count", Integer.class),
                weekdays == null ? List.of() : Arrays.stream((String[]) weekdays.getArray()).map(DayOfWeek::valueOf).toList(),
                after == null ? null : TemplateRuleDtos.Shift.valueOf(after),
                next == null ? null : TemplateRuleDtos.Shift.valueOf(next),
                Strength.valueOf(rs.getString("strength")), rs.getObject("weight", Integer.class),
                rs.getObject("valid_from", LocalDate.class), rs.getObject("valid_to", LocalDate.class));
    }
}
