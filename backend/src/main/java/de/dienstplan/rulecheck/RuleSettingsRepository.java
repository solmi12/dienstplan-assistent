package de.dienstplan.rulecheck;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import de.dienstplan.rules.Category;
import de.dienstplan.rules.Requirement;
import de.dienstplan.rules.RuleSettings;
import de.dienstplan.rules.Strength;

/**
 * Tables rule and requirement. Per rule type the row valid on a day counts (latest valid_from);
 * no row = the default of {@link RuleType}. Params (JSON): {"hours": 11} for rules with a number,
 * {"onlyPercent": 80, "likesPercent": 70, "minShifts": 10 (optional)} for PREFERENCE_LEARNING,
 * {"minFreeWeekends": 1, "minWorkedWeekends": 1} for WEEKENDS.
 * A SWITCH (AZUBI_COUNTS_AS_HELFER) is stored as active = on/off.
 */
@Repository
class RuleSettingsRepository {

    /** One saved setting (one row of table rule). */
    record Row(UUID id, RuleType type, boolean active, Strength strength, Integer weight, BigDecimal hours,
               Integer onlyPercent, Integer likesPercent, Integer minShifts, Integer minFreeWeekends,
               Integer minWorkedWeekends, LocalDate validFrom, LocalDate validTo) {
    }

    /** The numbers of a setting (JSON column params); null = the rule has no such number. */
    record Params(BigDecimal hours, Integer onlyPercent, Integer likesPercent, Integer minShifts,
                  Integer minFreeWeekends, Integer minWorkedWeekends) {

        String json() {
            Map<String, Object> values = new java.util.LinkedHashMap<>();
            if (hours != null) {
                values.put("hours", hours.toPlainString());
            }
            values.put("onlyPercent", onlyPercent);
            values.put("likesPercent", likesPercent);
            values.put("minShifts", minShifts);
            values.put("minFreeWeekends", minFreeWeekends);
            values.put("minWorkedWeekends", minWorkedWeekends);
            return values.entrySet().stream().filter(e -> e.getValue() != null)
                    .map(e -> "\"%s\": %s".formatted(e.getKey(), e.getValue()))
                    .collect(java.util.stream.Collectors.joining(", ", "{", "}"));
        }
    }

    private static final String PARAM_COLUMNS = """
            params->>'hours' AS hours, params->>'onlyPercent' AS only_percent,
            params->>'likesPercent' AS likes_percent, params->>'minShifts' AS min_shifts,
            params->>'minFreeWeekends' AS min_free_weekends, params->>'minWorkedWeekends' AS min_worked_weekends""";

    private final JdbcTemplate jdbc;
    private final TemplateRuleRepository templateRules;

    RuleSettingsRepository(JdbcTemplate jdbc, TemplateRuleRepository templateRules) {
        this.jdbc = jdbc;
        this.templateRules = templateRules;
    }

    /** The settings for the rules module (also the PDL's template rules), as valid on {@code day}. */
    RuleSettings validOn(UUID home, LocalDate day) {
        RuleSettings settings = RuleSettings.defaults();
        Set<String> inactive = new HashSet<>();
        Map<String, Strength> strengths = new HashMap<>();
        for (Row row : rowsValidOn(home, day).values()) {
            String type = row.type().name();
            switch (row.type()) {
                case REST_TIME -> settings = settings.withRestTimeHours(hoursOr(row, RuleType.REST_TIME));
                case MAX_HOURS_PER_DAY -> settings = settings.withMaxHoursPerDay(hoursOr(row, RuleType.MAX_HOURS_PER_DAY));
                case AZUBI_COUNTS_AS_HELFER -> settings = settings.withAzubiCountsAsHelfer(row.active());
                case HOURS_NEAR_SOLL -> settings = settings.withSollDeviation(row.hours());
                case WEEKENDS -> settings = settings.withWeekends(RuleSettingsService.minFreeWeekends(row),
                        RuleSettingsService.minWorkedWeekends(row));
                default -> {
                    // rules without numbers: only on/off and strength
                }
            }
            if (row.type().kind == RuleType.Kind.RULE) {
                if (!row.active()) {
                    inactive.add(type);
                }
                strengths.put(type, row.strength());
            }
        }
        return settings.withRequirements(requirements(home, day)).withInactiveRules(inactive).withStrengths(strengths)
                .withTemplateRules(templateRules.validOn(home, day).stream().map(TemplateRuleRepository::toRule).toList());
    }

    /** Weights of the soft rules valid on {@code day}: catalogue rules and template rules. */
    RuleWeights weightsValidOn(UUID home, LocalDate day) {
        Map<String, Integer> catalogue = new HashMap<>();
        for (Row row : rowsValidOn(home, day).values()) {
            if (row.type().kind == RuleType.Kind.RULE && row.strength() == Strength.SOFT && row.weight() != null) {
                catalogue.put(row.type().name(), row.weight());
            }
        }
        List<RuleWeights.TemplateWeight> templates = templateRules.validOn(home, day).stream()
                .filter(r -> r.strength() == Strength.SOFT && r.weight() != null)
                .map(r -> new RuleWeights.TemplateWeight(r.template().name(), r.employeeId(), r.weight())).toList();
        return new RuleWeights(catalogue, templates);
    }

    private static double hoursOr(Row row, RuleType type) {
        return (row.hours() != null ? row.hours() : type.defaultHours).doubleValue();
    }

    /** Saved rows valid on {@code day}, by type. Types without a row are missing (= default). */
    Map<RuleType, Row> rowsValidOn(UUID home, LocalDate day) {
        Map<RuleType, Row> result = new HashMap<>();
        jdbc.query("""
                SELECT DISTINCT ON (type) id, type, active, strength, weight, %s, valid_from, valid_to
                FROM rule
                WHERE home_id = ? AND valid_from <= ? AND (valid_to IS NULL OR valid_to >= ?)
                ORDER BY type, valid_from DESC""".formatted(PARAM_COLUMNS), rs -> {
            Row row = row(rs);
            if (row != null) {
                result.put(row.type(), row);
            }
        }, home, day, day);
        return result;
    }

    /** The row of a type with the latest valid_from (also a future one), if any. */
    Optional<Row> latest(UUID home, RuleType type) {
        return jdbc.query("""
                        SELECT id, type, active, strength, weight, %s, valid_from, valid_to
                        FROM rule WHERE home_id = ? AND type = ? ORDER BY valid_from DESC LIMIT 1""".formatted(PARAM_COLUMNS),
                (rs, n) -> row(rs), home, type.name()).stream().findFirst();
    }

    UUID insert(UUID home, RuleType type, boolean active, Strength strength, Integer weight, Params params,
                LocalDate validFrom) {
        return jdbc.queryForObject("""
                        INSERT INTO rule (home_id, type, params, strength, weight, valid_from, active)
                        VALUES (?, ?, ?::jsonb, ?, ?, ?, ?) RETURNING id""", UUID.class,
                home, type.name(), params.json(), strength.name(), weight, validFrom, active);
    }

    void update(UUID id, boolean active, Strength strength, Integer weight, Params params) {
        jdbc.update("UPDATE rule SET active = ?, strength = ?, weight = ?, params = ?::jsonb WHERE id = ?",
                active, strength.name(), weight, params.json(), id);
    }

    void endOn(UUID id, LocalDate lastDay) {
        jdbc.update("UPDATE rule SET valid_to = ? WHERE id = ?", lastDay, id);
    }

    /** null for a type the program does not know (old or foreign row): ignored. */
    private static Row row(java.sql.ResultSet rs) throws java.sql.SQLException {
        RuleType type;
        try {
            type = RuleType.valueOf(rs.getString("type"));
        } catch (IllegalArgumentException unknown) {
            return null;
        }
        String hours = rs.getString("hours");
        String only = rs.getString("only_percent");
        String likes = rs.getString("likes_percent");
        String minShifts = rs.getString("min_shifts");
        String minFree = rs.getString("min_free_weekends");
        String minWorked = rs.getString("min_worked_weekends");
        Integer weight = rs.getObject("weight", Integer.class);
        return new Row(rs.getObject("id", UUID.class), type, rs.getBoolean("active"),
                Strength.valueOf(rs.getString("strength")), weight,
                hours == null ? null : new BigDecimal(hours),
                only == null ? null : Integer.valueOf(only), likes == null ? null : Integer.valueOf(likes),
                minShifts == null ? null : Integer.valueOf(minShifts),
                minFree == null ? null : Integer.valueOf(minFree), minWorked == null ? null : Integer.valueOf(minWorked),
                rs.getObject("valid_from", LocalDate.class), rs.getObject("valid_to", LocalDate.class));
    }

    /** Staffing rows valid on {@code day} (the plan start): old plans keep their numbers. */
    private List<Requirement> requirements(UUID home, LocalDate day) {
        return jdbc.query("""
                        SELECT building_id, category, min_fachkraft, min_helfer, ideal_fachkraft, ideal_helfer
                        FROM requirement
                        WHERE home_id = ? AND valid_from <= ? AND (valid_to IS NULL OR valid_to >= ?)""",
                (rs, n) -> new Requirement(rs.getObject("building_id", UUID.class),
                        Category.valueOf(rs.getString("category")), rs.getInt("min_fachkraft"), rs.getInt("min_helfer"),
                        rs.getObject("ideal_fachkraft", Integer.class), rs.getObject("ideal_helfer", Integer.class)),
                home, day, day);
    }
}
