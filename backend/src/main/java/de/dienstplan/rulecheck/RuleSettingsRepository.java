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
 * {"onlyPercent": 90, "likesPercent": 70, "minShifts": 10 (optional)} for PREFERENCE_LEARNING.
 * A SWITCH (AZUBI_COUNTS_AS_HELFER) is stored as active = on/off.
 */
@Repository
class RuleSettingsRepository {

    /** One saved setting (one row of table rule). */
    record Row(UUID id, RuleType type, boolean active, Strength strength, Integer weight, BigDecimal hours,
               Integer onlyPercent, Integer likesPercent, Integer minShifts, LocalDate validFrom, LocalDate validTo) {
    }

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
        return settings.withRequirements(requirements(home)).withInactiveRules(inactive).withStrengths(strengths)
                .withTemplateRules(templateRules.validOn(home, day).stream().map(TemplateRuleRepository::toRule).toList());
    }

    private static double hoursOr(Row row, RuleType type) {
        return (row.hours() != null ? row.hours() : type.defaultHours).doubleValue();
    }

    /** Saved rows valid on {@code day}, by type. Types without a row are missing (= default). */
    Map<RuleType, Row> rowsValidOn(UUID home, LocalDate day) {
        Map<RuleType, Row> result = new HashMap<>();
        jdbc.query("""
                SELECT DISTINCT ON (type) id, type, active, strength, weight, params->>'hours' AS hours,
                       params->>'onlyPercent' AS only_percent, params->>'likesPercent' AS likes_percent,
                       params->>'minShifts' AS min_shifts, valid_from, valid_to
                FROM rule
                WHERE home_id = ? AND valid_from <= ? AND (valid_to IS NULL OR valid_to >= ?)
                ORDER BY type, valid_from DESC""", rs -> {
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
                        SELECT id, type, active, strength, weight, params->>'hours' AS hours,
                               params->>'onlyPercent' AS only_percent, params->>'likesPercent' AS likes_percent,
                       params->>'minShifts' AS min_shifts, valid_from, valid_to
                        FROM rule WHERE home_id = ? AND type = ? ORDER BY valid_from DESC LIMIT 1""",
                (rs, n) -> row(rs), home, type.name()).stream().findFirst();
    }

    UUID insert(UUID home, RuleType type, boolean active, Strength strength, Integer weight, BigDecimal hours,
                Integer onlyPercent, Integer likesPercent, Integer minShifts, LocalDate validFrom) {
        return jdbc.queryForObject("""
                        INSERT INTO rule (home_id, type, params, strength, weight, valid_from, active)
                        VALUES (?, ?, ?::jsonb, ?, ?, ?, ?) RETURNING id""", UUID.class,
                home, type.name(), params(hours, onlyPercent, likesPercent, minShifts), strength.name(), weight, validFrom, active);
    }

    void update(UUID id, boolean active, Strength strength, Integer weight, BigDecimal hours, Integer onlyPercent,
                Integer likesPercent, Integer minShifts) {
        jdbc.update("UPDATE rule SET active = ?, strength = ?, weight = ?, params = ?::jsonb WHERE id = ?",
                active, strength.name(), weight, params(hours, onlyPercent, likesPercent, minShifts), id);
    }

    void endOn(UUID id, LocalDate lastDay) {
        jdbc.update("UPDATE rule SET valid_to = ? WHERE id = ?", lastDay, id);
    }

    private static String params(BigDecimal hours, Integer onlyPercent, Integer likesPercent, Integer minShifts) {
        if (onlyPercent != null) {
            return "{\"onlyPercent\": %d, \"likesPercent\": %d%s}".formatted(onlyPercent, likesPercent,
                    minShifts == null ? "" : ", \"minShifts\": " + minShifts);
        }
        return hours == null ? "{}" : "{\"hours\": " + hours.toPlainString() + "}";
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
        Integer weight = rs.getObject("weight", Integer.class);
        return new Row(rs.getObject("id", UUID.class), type, rs.getBoolean("active"),
                Strength.valueOf(rs.getString("strength")), weight,
                hours == null ? null : new BigDecimal(hours),
                only == null ? null : Integer.valueOf(only), likes == null ? null : Integer.valueOf(likes),
                minShifts == null ? null : Integer.valueOf(minShifts),
                rs.getObject("valid_from", LocalDate.class), rs.getObject("valid_to", LocalDate.class));
    }

    private List<Requirement> requirements(UUID home) {
        return jdbc.query("""
                        SELECT building_id, category, min_fachkraft, min_helfer, ideal_fachkraft, ideal_helfer
                        FROM requirement WHERE home_id = ?""",
                (rs, n) -> new Requirement(rs.getObject("building_id", UUID.class),
                        Category.valueOf(rs.getString("category")), rs.getInt("min_fachkraft"), rs.getInt("min_helfer"),
                        rs.getObject("ideal_fachkraft", Integer.class), rs.getObject("ideal_helfer", Integer.class)),
                home);
    }
}
