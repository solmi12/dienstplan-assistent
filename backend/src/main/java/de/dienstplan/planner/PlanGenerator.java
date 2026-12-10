package de.dienstplan.planner;

import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import ai.timefold.solver.core.api.solver.Solver;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationCompositionStyle;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;

import de.dienstplan.rules.Assignment;
import de.dienstplan.rules.Building;
import de.dienstplan.rules.Category;
import de.dienstplan.rules.Employee;
import de.dienstplan.rules.Plan;
import de.dienstplan.rules.QualificationGroup;
import de.dienstplan.rules.Requirement;
import de.dienstplan.rules.RuleChecker;
import de.dienstplan.rules.RuleSettings;
import de.dienstplan.rules.StaffCount;
import de.dienstplan.rules.Strength;
import de.dienstplan.rules.Violation;

/**
 * Fills a month's open places (M6 step 1), pure: no database, no web.
 * <ul>
 *   <li>Every existing entry is fixed and stays as it is (locked or not).</li>
 *   <li>Open places per day, staffing line and shift kind = minimum minus what the fixed entries already give
 *       (counted like the rule check, {@link StaffCount}; extra Fachkräfte fill Helfer places). Station lines
 *       first; a whole-home line then also counts the places of the station lines. "Better" numbers: extra places on top
 *       that may stay open at the PDL's IDEAL_STAFF weight (soft), never listed as open places.</li>
 *   <li>A place may only go to someone active that day, without any entry that day, of a fitting group, allowed
 *       on the code and in the station. The solver picks among them; a place nobody can take stays open.</li>
 *   <li>The result is checked once with the full rule check, exactly like "Regeln prüfen".</li>
 * </ul>
 */
public final class PlanGenerator {

    /** The code of a place on a day, or null if the home has none for that kind and group. */
    @FunctionalInterface
    public interface CodeChoice {
        SlotCode on(LocalDate day, Category kind, SlotGroup group);
    }

    /**
     * @param employees every employee who may get places (the generator keeps those active on each day)
     * @param fixed     the month's entries, never changed
     * @param settings  the rule settings valid on the 1st, staffing lines included
     * @param weights   the PDL's weight of a soft violation, or null if none is set
     */
    /**
     * @param avoid person + day pairs earlier variants already used: each repeat costs a little, below every real
     *              rule (only decides between otherwise equal plans), so the variants differ
     */
    /**
     * @param wishes confirmed "lieber" and "stay in the home station" with the PDL's weights (planner only)
     */
    public record Input(YearMonth month, List<Building> buildings, List<Employee> employees, List<Assignment> fixed,
                        RuleSettings settings, Function<Violation, Integer> weights, CodeChoice codes, Duration timeLimit,
                        Set<Placement> avoid, Wishes wishes) {

        public Input(YearMonth month, List<Building> buildings, List<Employee> employees, List<Assignment> fixed,
                     RuleSettings settings, Function<Violation, Integer> weights, CodeChoice codes, Duration timeLimit,
                     Set<Placement> avoid) {
            this(month, buildings, employees, fixed, settings, weights, codes, timeLimit, avoid, Wishes.NONE);
        }

        /** The first variant: nothing to avoid. */
        public Input(YearMonth month, List<Building> buildings, List<Employee> employees, List<Assignment> fixed,
                     RuleSettings settings, Function<Violation, Integer> weights, CodeChoice codes, Duration timeLimit) {
            this(month, buildings, employees, fixed, settings, weights, codes, timeLimit, Set.of());
        }
    }

    /**
     * Soft wishes the planner follows and the rule check never reports:
     * <ul>
     *   <li>"Lieber" (user decision 2026-11-27): the shift kinds a person likes, confirmed by the PDL. Each new place of
     *       another kind costs {@code likesWeight} (the PDL's LIKES weight, 1 if none set).</li>
     *   <li>Stay in the home station (user decision 2026-11-25, soft planner rule): each new place on another station
     *       than the person's home station costs {@code otherStationWeight} (HOME_STATION weight, 1 if none set).
     *       A whole-home place takes the home station anyway; a person without home station costs nothing.</li>
     * </ul>
     * Weight 0 = wish off. Fixed entries never count: the planner cannot change them.
     */
    public record Wishes(Map<UUID, Set<Category>> likes, int likesWeight, int otherStationWeight) {

        public static final Wishes NONE = new Wishes(Map.of(), 0, 0);

        public Wishes {
            likes = Map.copyOf(likes);
        }

        /** Only "lieber" (tests). */
        public static Wishes likes(Map<UUID, Set<Category>> likes, int weight) {
            return new Wishes(likes, weight, 0);
        }

        /** Does this place go against the person's "lieber"? No "lieber" or wish off = never. */
        public boolean againstLikes(Employee e, Category kind) {
            Set<Category> liked = likes.get(e.id());
            return likesWeight > 0 && liked != null && !liked.isEmpty() && !liked.contains(kind);
        }

        /** Is this place on a station other than the person's home station? Wish off = never. */
        public boolean otherStation(Employee e, UUID buildingId) {
            return otherStationWeight > 0 && buildingId != null && e.homeBuildingId() != null
                    && !e.homeBuildingId().equals(buildingId);
        }

        long penalty(Employee e, Category kind, UUID buildingId) {
            return (againstLikes(e, kind) ? likesWeight : 0) + (otherStation(e, buildingId) ? otherStationWeight : 0);
        }
    }

    /** A person on a day (which place does not matter for telling variants apart). */
    public record Placement(UUID employeeId, LocalDate day) {
    }

    /**
     * One filled place. @param againstLikes the shift kind is not one of the person's confirmed "lieber";
     * otherStation the place is not on the person's home station (only when HOME_STATION is on)
     */
    public record Generated(Employee employee, LocalDate day, SlotCode code, UUID buildingId, boolean againstLikes,
                            boolean otherStation) {
    }

    /** A place nobody could take. @param buildingId the line's station, null = whole home */
    public record OpenSlot(LocalDate day, UUID buildingId, Category kind, SlotGroup group) {
    }

    /**
     * @param hard        hard violations of the full rule check, without the questions
     * @param ask         questions for the PDL in it ("kann nur" not confirmed, "Gruppe fehlt"; HARD in the rule check)
     * @param softPenalty soft rules × PDL weight of the result, plus the wishes' weights ("lieber", home station)
     * @param violations  the full rule check of the result
     */
    public record Result(List<Generated> generated, List<OpenSlot> open, int hard, int ask, long softPenalty,
                         List<Violation> violations) {
    }

    /** A kind and group that has open places but no code (the PDL must first import a month). */
    public static final class MissingCodeException extends RuntimeException {

        private final Category kind;
        private final SlotGroup group;

        MissingCodeException(Category kind, SlotGroup group) {
            super("No code for " + kind + " / " + group);
            this.kind = kind;
            this.group = group;
        }

        public Category kind() {
            return kind;
        }

        public SlotGroup group() {
            return group;
        }
    }

    public Result generate(Input in) {
        LocalDate from = in.month().atDay(1);
        LocalDate to = in.month().atEndOfMonth();
        List<Slot> slots = slots(in, from, to);

        Map<UUID, List<Assignment>> fixedOf = new HashMap<>();
        in.fixed().forEach(a -> fixedOf.computeIfAbsent(a.employee().id(), id -> new ArrayList<>()).add(a));
        PlannerContext context = new PlannerContext(from, to, in.buildings(), in.employees(), fixedOf, in.settings(), in.weights(),
                in.avoid(), slots.size() + 1L, in.wishes());
        PlannerSolution best = slots.isEmpty() ? new PlannerSolution(slots, context) : solve(new PlannerSolution(slots, context), in.timeLimit());

        List<Generated> generated = new ArrayList<>();
        List<OpenSlot> open = new ArrayList<>();
        for (Slot s : best.getSlots()) {
            if (s.getEmployee() == null) {
                if (s.isIdeal()) {
                    continue; // a "better" place left empty: the rule check reports IDEAL_STAFF
                }
                open.add(new OpenSlot(s.getDay(), s.getLineBuildingId(), s.getCode().code().category(), s.getGroup()));
            } else {
                UUID station = s.buildingFor(s.getEmployee());
                generated.add(new Generated(s.getEmployee(), s.getDay(), s.getCode(), station,
                        in.wishes().againstLikes(s.getEmployee(), s.getCode().code().category()),
                        in.wishes().otherStation(s.getEmployee(), station)));
            }
        }
        generated.sort(Comparator.comparing(Generated::day).thenComparing(g -> g.employee().name()));

        List<Assignment> all = new ArrayList<>(in.fixed());
        generated.forEach(g -> all.add(new Assignment(g.employee(), g.day(), g.code().code(), g.buildingId())));
        Set<Employee> people = new HashSet<>(in.employees());
        in.fixed().forEach(a -> people.add(a.employee()));
        List<Violation> violations = new RuleChecker().check(new Plan(from, to, in.buildings(), List.copyOf(people), all), in.settings());
        // the soft level is real soft penalty × repeatFactor + repeats: report the real one only
        long soft = best.getScore() == null ? 0 : -best.getScore().softScore() / context.repeatFactor();
        Map<UUID, Employee> byId = new HashMap<>();
        people.forEach(e -> byId.put(e.id(), e));
        int ask = (int) violations.stream()
                .filter(v -> v.strength() == de.dienstplan.rules.Strength.HARD && v.employeeId() != null
                        && byId.containsKey(v.employeeId())
                        && PlannerContext.isQuestion(byId.get(v.employeeId()), v)).count();
        int hard = (int) violations.stream().filter(v -> v.strength() == de.dienstplan.rules.Strength.HARD).count() - ask;
        return new Result(generated, open, hard, ask, soft, violations);
    }

    /** Where the result puts people: to be avoided by the next variant. */
    public static Set<Placement> placements(Result result) {
        Set<Placement> used = new HashSet<>();
        result.generated().forEach(g -> used.add(new Placement(g.employee().id(), g.day())));
        return used;
    }

    static final String IDEAL_STAFF = "IDEAL_STAFF";

    /** Unchanged best score this long after the hard rules are kept = done (soft rules only polish). */
    private static final Duration SETTLED = Duration.ofSeconds(5);

    /**
     * Stops at the time limit, or earlier once no hard rule is broken and the result has not improved for
     * {@link #SETTLED}. A month nobody can fill completely runs until the time limit (best plan found).
     */
    private static PlannerSolution solve(PlannerSolution problem, Duration limit) {
        TerminationConfig settled = new TerminationConfig()
                .withTerminationCompositionStyle(TerminationCompositionStyle.AND)
                .withTerminationConfigList(List.of(new TerminationConfig().withBestScoreFeasible(true),
                        new TerminationConfig().withUnimprovedSpentLimit(SETTLED)));
        SolverConfig config = new SolverConfig()
                .withSolutionClass(PlannerSolution.class)
                .withEntityClasses(Slot.class)
                .withEasyScoreCalculatorClass(PlannerScore.class)
                .withTerminationConfig(new TerminationConfig()
                        .withTerminationCompositionStyle(TerminationCompositionStyle.OR)
                        .withTerminationConfigList(List.of(new TerminationConfig().withSpentLimit(limit), settled)));
        Solver<PlannerSolution> solver = SolverFactory.<PlannerSolution>create(config).buildSolver();
        return solver.solve(problem);
    }

    // ---- open places ----

    private static List<Slot> slots(Input in, LocalDate from, LocalDate to) {
        boolean azubi = in.settings().azubiCountsAsHelfer();
        boolean ideal = in.settings().isActive(IDEAL_STAFF);
        boolean idealHard = in.settings().strengthOf(IDEAL_STAFF, Strength.SOFT) == Strength.HARD;
        List<Requirement> lines = new ArrayList<>(in.settings().requirements());
        lines.sort(Comparator.comparing(r -> r.buildingId() == null)); // station lines first
        Map<UUID, Set<LocalDate>> busy = new HashMap<>();
        in.fixed().forEach(a -> busy.computeIfAbsent(a.employee().id(), id -> new HashSet<>()).add(a.date()));

        List<Slot> slots = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            Map<Category, int[]> planned = new HashMap<>(); // places of station lines this day: [fachkraft, helfer]
            for (Requirement line : lines) {
                Category kind = line.category();
                StaffCount fixedCount = StaffCount.of(in.fixed(), day, kind, line.buildingId(), azubi);
                int fachkraft = fixedCount.fachkraft();
                int helfer = fixedCount.helfer();
                if (line.buildingId() == null) {
                    int[] p = planned.getOrDefault(kind, new int[2]);
                    fachkraft += p[0];
                    helfer += p[1];
                }
                int fachkraftGap = Math.max(0, line.minFachkraft() - fachkraft);
                int helferGap = Math.max(0, line.minHelfer() - helfer - Math.max(0, fachkraft - line.minFachkraft()));
                for (int i = 0; i < fachkraftGap; i++) {
                    slots.add(slot(in, slots.size(), day, line, SlotGroup.FACHKRAFT, busy, azubi));
                }
                for (int i = 0; i < helferGap; i++) {
                    slots.add(slot(in, slots.size(), day, line, SlotGroup.HELFER, busy, azubi));
                }
                if (line.buildingId() != null) {
                    int[] p = planned.computeIfAbsent(kind, k -> new int[2]);
                    p[0] += fachkraftGap;
                    p[1] += helferGap;
                }
                if (ideal) {
                    // "better" numbers on top, counted as if the minimum places were filled; the rule check decides
                    int fkAfterMin = Math.max(fachkraft, line.minFachkraft());
                    int idealFkGap = Math.max(0, line.idealFachkraftOrMin() - fkAfterMin);
                    int helferAfterMin = helfer + helferGap + Math.max(0, fachkraft - line.idealFachkraftOrMin());
                    int idealHelferGap = Math.max(0, line.idealHelferOrMin() - helferAfterMin);
                    int weight = idealWeight(in, day, line);
                    for (int i = 0; i < idealFkGap; i++) {
                        idealSlot(in, slots, day, line, SlotGroup.FACHKRAFT, busy, azubi, weight, idealHard);
                    }
                    for (int i = 0; i < idealHelferGap; i++) {
                        idealSlot(in, slots, day, line, SlotGroup.HELFER, busy, azubi, weight, idealHard);
                    }
                }
            }
        }
        return slots;
    }

    /** The PDL's weight of a missed "better" number on this day and line (null = 1, as for every soft rule). */
    private static int idealWeight(Input in, LocalDate day, Requirement line) {
        Integer w = in.weights().apply(new Violation(IDEAL_STAFF, Strength.SOFT, day, null, line.buildingId(), "", null));
        return w == null ? 1 : w;
    }

    /** A "better" place; none if no code is known for it (a "better" number never stops the planner). */
    private static void idealSlot(Input in, List<Slot> slots, LocalDate day, Requirement line, SlotGroup group,
                                  Map<UUID, Set<LocalDate>> busy, boolean azubi, int weight, boolean hard) {
        SlotCode code = in.codes().on(day, line.category(), group);
        if (code == null) {
            return;
        }
        Slot base = slot(in, slots.size(), day, line, group, busy, azubi);
        slots.add(new Slot(base.getId(), day, line.buildingId(), group, code, base.getCandidates(), weight, hard));
    }

    private static Slot slot(Input in, int id, LocalDate day, Requirement line, SlotGroup group,
                             Map<UUID, Set<LocalDate>> busy, boolean azubiCountsAsHelfer) {
        SlotCode code = in.codes().on(day, line.category(), group);
        if (code == null) {
            throw new MissingCodeException(line.category(), group);
        }
        List<Employee> candidates = in.employees().stream()
                .filter(e -> e.isActiveOn(day))
                .filter(e -> !busy.getOrDefault(e.id(), Set.of()).contains(day))
                .filter(e -> fits(e.qualification(), group, code, azubiCountsAsHelfer))
                .filter(e -> line.buildingId() == null || e.buildings().isEmpty() || e.buildings().contains(line.buildingId()))
                .sorted(Comparator.comparing(Employee::name))
                .toList();
        return new Slot(id, day, line.buildingId(), group, code, candidates);
    }

    /**
     * Fachkraft place: a Fachkraft on a code open to Fachkräfte (else she would count as Helfer). Helfer place: a
     * Helfer, a Fachkraft, or an Azubi if Azubis count as Helfer; on a code open to that group (Azubi = Helfer).
     * "Who may work it" not set yet = open to everyone, as in the rule check.
     */
    private static boolean fits(QualificationGroup q, SlotGroup group, SlotCode code, boolean azubiCountsAsHelfer) {
        if (q == null) {
            return false;
        }
        Set<QualificationGroup> allowed = code.code().allowed();
        if (group == SlotGroup.FACHKRAFT) {
            return q == QualificationGroup.FACHKRAFT && (allowed == null || allowed.contains(QualificationGroup.FACHKRAFT));
        }
        return switch (q) {
            case HELFER, FACHKRAFT -> allowed == null || allowed.contains(q);
            case AZUBI -> azubiCountsAsHelfer && (allowed == null || allowed.contains(QualificationGroup.AZUBI)
                    || allowed.contains(QualificationGroup.HELFER));
            default -> false;
        };
    }
}
