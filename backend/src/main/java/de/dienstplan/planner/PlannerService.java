package de.dienstplan.planner;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntConsumer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.audit.AuditLog;
import de.dienstplan.rulecheck.HomeRules;
import de.dienstplan.rulecheck.RuleCheckResponse;
import de.dienstplan.rulecheck.RuleCheckService;
import de.dienstplan.rules.Assignment;
import de.dienstplan.rules.Building;
import de.dienstplan.rules.Category;
import de.dienstplan.rules.Employee;
import de.dienstplan.rules.ShiftCode;
import de.dienstplan.rules.Strength;
import de.dienstplan.rules.TimeRange;
import de.dienstplan.rules.Violation;
import de.dienstplan.tenant.TenantContext;
import de.dienstplan.web.FieldProblemException;

/**
 * Loads a month's plan, lets {@link PlanGenerator} fill its open places three times (each run avoids where the
 * earlier ones put people, so the variants differ) and saves up to three schedules with status SUGGESTION,
 * variant 1 = best: copies of the plan's entries plus the new ones (source SOLVER, not locked). A run that equals
 * an earlier one is dropped. The month's plan itself is not changed. A new run replaces the month's suggestions.
 */
@Service
class PlannerService {

    /** Three plans (user decision 2026-11-27: top 3 by score). */
    static final int VARIANTS = 3;

    private static final String[] MONTHS = {"Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August",
            "September", "Oktober", "November", "Dezember"};

    private final JdbcTemplate jdbc;
    private final RuleCheckService rules;
    private final AuditLog audit;
    private final Duration timeLimit;
    private final PlanGenerator generator = new PlanGenerator();

    PlannerService(JdbcTemplate jdbc, RuleCheckService rules, AuditLog audit,
                   @Value("${dienstplan.planner.time-limit:30s}") Duration timeLimit) {
        this.jdbc = jdbc;
        this.rules = rules;
        this.audit = audit;
        this.timeLimit = timeLimit;
    }

    @Transactional
    public GenerateResponse generate(YearMonth month) {
        return generate(month, run -> { });
    }

    /** The time each of the three runs may take (the planner time limit / 3). */
    Duration perVariant() {
        return timeLimit.dividedBy(VARIANTS);
    }

    /**
     * As {@link #generate(YearMonth)}, telling {@code onRun} when run 1, 2, 3 starts (for the job's progress).
     */
    @Transactional
    public GenerateResponse generate(YearMonth month, IntConsumer onRun) {
        UUID home = TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
        LocalDate first = month.atDay(1);
        UUID plan = jdbc.query("""
                        SELECT id FROM schedule WHERE home_id = ? AND month = ? AND status IN ('CHOSEN', 'PLANNING')
                        ORDER BY created_at DESC LIMIT 1""", (rs, n) -> rs.getObject("id", UUID.class), home, first)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Für %s gibt es keinen Plan".formatted(monthName(month))));

        HomeRules homeRules = rules.homeRules(month);
        List<Assignment> fixed = entries("SELECT employee_id, date, shift_code_id, building_id FROM assignment WHERE schedule_id = ?",
                homeRules, plan);
        List<Assignment> imported = imported(home, homeRules);
        PlanGenerator.CodeChoice codes = codeChoice(home, homeRules, imported);

        PlanGenerator.Wishes wishes = wishes(homeRules, first);

        List<PlanGenerator.Result> results = new ArrayList<>();
        Set<PlanGenerator.Placement> used = new HashSet<>();
        List<Set<PlanGenerator.Placement>> seen = new ArrayList<>();
        Duration perVariant = perVariant();
        for (int run = 0; run < VARIANTS; run++) {
            onRun.accept(run + 1);
            PlanGenerator.Result result;
            try {
                result = generator.generate(new PlanGenerator.Input(month, homeRules.buildings(),
                        List.copyOf(homeRules.employees().values()), fixed, homeRules.settings(), homeRules.weights()::weightOf,
                        codes, perVariant, Set.copyOf(used), wishes));
            } catch (PlanGenerator.MissingCodeException e) {
                throw new FieldProblemException("month", missingCode(e, imported));
            }
            Set<PlanGenerator.Placement> placements = PlanGenerator.placements(result);
            if (seen.contains(placements)) {
                break; // nothing else possible without making it worse: fewer variants
            }
            seen.add(placements);
            used.addAll(placements);
            results.add(result);
        }
        results.sort(BEST_FIRST);

        deleteSuggestions(home, first);
        List<GenerateResponse.Variant> variants = new ArrayList<>();
        for (int i = 0; i < results.size(); i++) {
            PlanGenerator.Result result = results.get(i);
            UUID suggestion = save(home, first, plan, i + 1, result);
            variants.add(variant(i + 1, suggestion, homeRules, result));
        }
        audit.record("GENERATE", "schedule", variants.get(0).suggestionId(), null, Map.of("month", month.toString(),
                "variants", variants.size(),
                "generated", results.get(0).generated().size(), "open", results.get(0).open().size()));
        return GenerateResponse.of(month.toString(), variants);
    }

    /** Fewest hard violations, then questions, then soft penalty, then open places; equal = the earlier run. */
    static final Comparator<PlanGenerator.Result> BEST_FIRST = Comparator
            .comparingInt(PlanGenerator.Result::hard)
            .thenComparingInt(PlanGenerator.Result::ask)
            .thenComparingLong(PlanGenerator.Result::softPenalty)
            .thenComparingInt(r -> r.open().size());

    /**
     * "Übernehmen": the suggestion's new entries (source SOLVER, not locked) go into the month's plan, then the
     * suggestion is deleted. Nothing in the plan is overwritten: if a person now has an entry on a day the
     * suggestion fills, or is no longer active that day, the plan has changed since the suggestion = 409.
     */
    @Transactional
    public AcceptResponse accept(YearMonth month, int variant) {
        UUID home = TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
        LocalDate first = month.atDay(1);
        UUID plan = jdbc.query("""
                        SELECT id FROM schedule WHERE home_id = ? AND month = ? AND status IN ('CHOSEN', 'PLANNING')
                        ORDER BY created_at DESC LIMIT 1 FOR UPDATE""", (rs, n) -> rs.getObject("id", UUID.class), home, first)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Für %s gibt es keinen Plan".formatted(monthName(month))));
        UUID suggestion = jdbc.query("SELECT id FROM schedule WHERE home_id = ? AND month = ? AND status = 'SUGGESTION' AND variant = ?",
                        (rs, n) -> rs.getObject("id", UUID.class), home, first, variant)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, variant == 1
                        ? "Für %s gibt es keinen Vorschlag – bitte zuerst „Plan vorschlagen“".formatted(monthName(month))
                        : "Für %s gibt es keinen Vorschlag %d".formatted(monthName(month), variant)));

        int changed = jdbc.queryForObject("""
                SELECT count(*) FROM assignment s
                JOIN employee e ON e.id = s.employee_id
                WHERE s.schedule_id = ? AND s.source = 'SOLVER'
                  AND (EXISTS (SELECT 1 FROM assignment p
                               WHERE p.schedule_id = ? AND p.employee_id = s.employee_id AND p.date = s.date)
                       OR s.date < e.active_from OR (e.active_until IS NOT NULL AND s.date > e.active_until))""",
                Integer.class, suggestion, plan);
        if (changed > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Der Plan wurde nach dem Vorschlag geändert – bitte „Plan vorschlagen“ neu starten");
        }

        int accepted = jdbc.update("""
                INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, building_id, locked, source)
                SELECT home_id, ?, employee_id, date, shift_code_id, building_id, false, 'SOLVER'
                FROM assignment WHERE schedule_id = ? AND source = 'SOLVER'""", plan, suggestion);
        deleteSuggestions(home, first); // the other variants were built on the old plan
        audit.record("ACCEPT", "schedule", plan, null, Map.of("month", month.toString(), "variant", variant, "accepted", accepted));
        return new AcceptResponse(month.toString(), variant, accepted);
    }

    /** Answer of "Übernehmen": the month, the variant taken and how many new entries went into its plan. */
    public record AcceptResponse(String month, int variant, int accepted) {
    }

    // ---- loading ----

    /** Entries as the rules see them; employee and code from the home's rules (every code version by id). */
    private List<Assignment> entries(String sql, HomeRules home, Object... args) {
        return jdbc.query(sql, (rs, n) -> new Assignment(home.employees().get(rs.getObject("employee_id", UUID.class)),
                rs.getObject("date", LocalDate.class), home.codes().get(rs.getObject("shift_code_id", UUID.class)),
                rs.getObject("building_id", UUID.class)), args);
    }

    /** The entries of the imported months (the CHOSEN plans' IMPORT entries). */
    private List<Assignment> imported(UUID home, HomeRules homeRules) {
        return entries("""
                SELECT a.employee_id, a.date, a.shift_code_id, a.building_id
                FROM assignment a JOIN schedule s ON s.id = a.schedule_id
                WHERE s.home_id = ? AND s.status = 'CHOSEN' AND a.source = 'IMPORT'""", homeRules, home);
    }

    /**
     * Why there is no code for a place: no import at all, or nobody of that group worked that kind in the imports;
     * people without group who worked care shifts there are named (they count for no group).
     */
    static String missingCode(PlanGenerator.MissingCodeException e, List<Assignment> imported) {
        String group = e.group() == SlotGroup.FACHKRAFT ? "Fachkraft" : "Helfer";
        String start = "Für %s (%s) ist kein Dienstcode bekannt".formatted(kindName(e.kind()), group);
        if (imported.isEmpty()) {
            return start + " – bitte zuerst einen Monat importieren";
        }
        long withoutGroup = imported.stream()
                .filter(a -> a.employee().qualification() == null && a.code().countsForCare() && a.code().isWorkingTime())
                .map(a -> a.employee().id()).distinct().count();
        String who = e.group() == SlotGroup.FACHKRAFT ? "keine Fachkraft" : "kein Helfer und kein Azubi";
        String text = "%s – in den importierten Monaten hat %s %s gearbeitet".formatted(start, who, kindName(e.kind()));
        if (withoutGroup > 0) {
            text += withoutGroup == 1 ? " (1 Person ohne Gruppe: bitte Gruppe festlegen)"
                    : " (%d Personen ohne Gruppe: bitte Gruppe festlegen)".formatted(withoutGroup);
        }
        return text;
    }

    /**
     * The code of a place: {@link SlotCodes} picks it from the imported months; on each day the version of that
     * code valid then (active versions only).
     */
    private PlanGenerator.CodeChoice codeChoice(UUID home, HomeRules homeRules, List<Assignment> imported) {
        Map<SlotCodes.Key, String> chosen = SlotCodes.mostUsed(imported);
        record Version(UUID id, LocalDate from, LocalDate to) {
        }
        Map<String, List<Version>> versions = new HashMap<>();
        jdbc.query("SELECT id, code, valid_from, valid_to FROM shift_code WHERE home_id = ? AND active", rs -> {
            versions.computeIfAbsent(rs.getString("code"), c -> new ArrayList<>()).add(new Version(rs.getObject("id", UUID.class),
                    rs.getObject("valid_from", LocalDate.class), rs.getObject("valid_to", LocalDate.class)));
        }, home);
        return (day, kind, group) -> {
            String code = chosen.get(new SlotCodes.Key(kind, group));
            if (code == null) {
                return null;
            }
            return versions.getOrDefault(code, List.of()).stream()
                    .filter(v -> !day.isBefore(v.from()) && (v.to() == null || !day.isAfter(v.to())))
                    .findFirst().map(v -> new SlotCode(v.id(), homeRules.codes().get(v.id()))).orElse(null);
        };
    }

    // ---- saving ----

    private void deleteSuggestions(UUID home, LocalDate first) {
        jdbc.update("""
                DELETE FROM assignment WHERE schedule_id IN (
                    SELECT id FROM schedule WHERE home_id = ? AND month = ? AND status = 'SUGGESTION')""", home, first);
        jdbc.update("DELETE FROM schedule WHERE home_id = ? AND month = ? AND status = 'SUGGESTION'", home, first);
    }

    private UUID save(UUID home, LocalDate first, UUID plan, int variant, PlanGenerator.Result result) {
        UUID suggestion = jdbc.queryForObject(
                "INSERT INTO schedule (home_id, month, variant, status) VALUES (?, ?, ?, 'SUGGESTION') RETURNING id",
                UUID.class, home, first, variant);
        jdbc.update("""
                INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, building_id, locked, source, mark)
                SELECT home_id, ?, employee_id, date, shift_code_id, building_id, locked, source, mark
                FROM assignment WHERE schedule_id = ?""", suggestion, plan);
        jdbc.batchUpdate("""
                INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, building_id, locked, source)
                VALUES (?, ?, ?, ?, ?, ?, false, 'SOLVER')""", result.generated().stream()
                .map(g -> new Object[] {home, suggestion, g.employee().id(), g.day(), g.code().versionId(), g.buildingId()})
                .toList());
        return suggestion;
    }

    /**
     * Confirmed "lieber" with the PDL's LIKES weight and "stay in the home station" with the HOME_STATION weight
     * (none set = 1); a rule turned off = weight 0 (ignored).
     */
    private PlanGenerator.Wishes wishes(HomeRules homeRules, LocalDate first) {
        int likesWeight = wishWeight(homeRules, LIKES, first);
        return new PlanGenerator.Wishes(likesWeight == 0 ? Map.of() : rules.confirmedLikes(), likesWeight,
                wishWeight(homeRules, HOME_STATION, first));
    }

    private static int wishWeight(HomeRules homeRules, String rule, LocalDate first) {
        if (!homeRules.settings().isActive(rule)) {
            return 0;
        }
        Integer weight = homeRules.weights().weightOf(new Violation(rule, Strength.SOFT, first, null, null, "", null));
        return weight == null ? 1 : weight;
    }

    static final String LIKES = "LIKES";
    static final String HOME_STATION = "HOME_STATION";

    // ---- answer ----

    private GenerateResponse.Variant variant(int number, UUID suggestion, HomeRules homeRules, PlanGenerator.Result result) {
        Map<UUID, String> stationCodes = new HashMap<>();
        homeRules.buildings().forEach(b -> stationCodes.put(b.id(), b.code()));
        Map<List<Object>, UUID> ids = new HashMap<>();
        jdbc.query("SELECT id, employee_id, date FROM assignment WHERE schedule_id = ? AND source = 'SOLVER'", rs -> {
            ids.put(List.of(rs.getObject("employee_id", UUID.class), rs.getObject("date", LocalDate.class)), rs.getObject("id", UUID.class));
        }, suggestion);

        List<GenerateResponse.GeneratedEntry> generated = result.generated().stream().map(g -> {
            ShiftCode c = g.code().code();
            return new GenerateResponse.GeneratedEntry(ids.get(List.of(g.employee().id(), g.day())), g.employee().id(),
                    g.employee().name(), g.day(), g.code().versionId(), c.code(), c.label(), c.category().name(),
                    time(c, 0, true), time(c, 0, false), time(c, 1, true), time(c, 1, false),
                    c.hours() == null ? null : c.hours().toPlainString(), stationCodes.get(g.buildingId()), false, g.againstLikes(), g.otherStation());
        }).toList();
        List<GenerateResponse.OpenSlotDto> open = result.open().stream().map(o -> new GenerateResponse.OpenSlotDto(o.day(),
                o.buildingId(), stationCodes.get(o.buildingId()), o.kind().name(), o.group().name())).toList();

        List<Violation> violations = result.violations();
        int hard = (int) violations.stream().filter(v -> v.strength() == Strength.HARD).count();
        int soft = (int) violations.stream().filter(v -> v.strength() == Strength.SOFT).count();
        // ruleCheck stays as POST /api/rule-check reports it; the score separates the questions
        RuleCheckResponse check = new RuleCheckResponse(hard, soft, violations.stream()
                .map(v -> new RuleCheckResponse.ViolationDto(v.rule(), v.strength().name(), v.date(), v.employeeId(),
                        v.buildingId(), v.message(), v.hint())).toList());
        return new GenerateResponse.Variant(number, suggestion, new GenerateResponse.Score(result.hard(), result.ask(), result.softPenalty()),
                generated, open, check);
    }

    private static String time(ShiftCode code, int range, boolean start) {
        if (code.times().size() <= range) {
            return null;
        }
        TimeRange r = code.times().get(range);
        LocalTime t = start ? r.start() : r.end();
        return t.toString();
    }

    private static String kindName(Category kind) {
        return switch (kind) {
            case FRUEH -> "Früh";
            case SPAET -> "Spät";
            case NACHT -> "Nacht";
            case GETEILT -> "Geteilt";
            default -> kind.name();
        };
    }

    private static String monthName(YearMonth month) {
        return MONTHS[month.getMonthValue() - 1] + " " + month.getYear();
    }
}
