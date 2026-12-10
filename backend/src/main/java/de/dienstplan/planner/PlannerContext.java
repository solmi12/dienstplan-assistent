package de.dienstplan.planner;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import de.dienstplan.rules.Assignment;
import de.dienstplan.rules.HoursNearSollRule;
import de.dienstplan.rules.HoursTarget;
import de.dienstplan.rules.Building;
import de.dienstplan.rules.Employee;
import de.dienstplan.rules.Plan;
import de.dienstplan.rules.RuleChecker;
import de.dienstplan.rules.RuleSettings;
import de.dienstplan.rules.Strength;
import de.dienstplan.rules.Violation;

/**
 * Everything around the open places that does not change while solving: the month, the people, their fixed
 * entries and the rule settings. Scores one person's month with the real {@link RuleChecker} and remembers
 * the result, because a solver step changes only one or two people.
 * <p>
 * Staffing (MIN_FACHKRAFT / MIN_STAFF) is not checked per person: every open place IS a missing person of the
 * staffing rule, so the score counts open places instead. The full rule check runs once on the result.
 */
final class PlannerContext {

    /** Penalty of one person's month: hard rules, questions for the PDL, soft rules × weight. */
    record PersonScore(long hard, long ask, long soft) {
    }

    private static final int CACHE_SIZE = 200_000;

    private final LocalDate from;
    private final LocalDate to;
    private final List<Building> buildings;
    private final List<Employee> employees;
    private final Map<UUID, List<Assignment>> fixedOf;
    private final RuleSettings perPersonSettings;
    private final Function<Violation, Integer> weights;
    private final java.util.Set<PlanGenerator.Placement> avoid;
    private final long repeatFactor;
    private final PlanGenerator.Wishes wishes;
    private final RuleChecker checker = new RuleChecker();
    private final Map<List<Object>, PersonScore> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<List<Object>, PersonScore> eldest) {
                    return size() > CACHE_SIZE;
                }
            });

    PlannerContext(LocalDate from, LocalDate to, List<Building> buildings, List<Employee> employees,
                   Map<UUID, List<Assignment>> fixedOf, RuleSettings settings, Function<Violation, Integer> weights,
                   java.util.Set<PlanGenerator.Placement> avoid, long repeatFactor,
                   PlanGenerator.Wishes wishes) {
        this.from = from;
        this.to = to;
        this.buildings = List.copyOf(buildings);
        this.employees = List.copyOf(employees);
        this.fixedOf = Map.copyOf(fixedOf);
        // staffing is scored by open places (see class comment), so no staffing lines here
        this.perPersonSettings = settings.withRequirements(List.of());
        this.weights = weights;
        this.avoid = java.util.Set.copyOf(avoid);
        this.repeatFactor = repeatFactor;
        this.wishes = wishes;
    }

    /** Soft penalty of giving this place to this person: "lieber" and home station wishes it goes against. */
    long wishPenalty(Employee e, Slot slot) {
        return wishes.penalty(e, slot.getCode().code().category(), slot.buildingFor(e));
    }

    /**
     * Real soft penalties are multiplied by this (more than the number of places), so that repeats of an earlier
     * variant (+1 each) never outweigh a single real soft penalty.
     */
    long repeatFactor() {
        return repeatFactor;
    }

    /** Did an earlier variant already put this person on this day? */
    boolean repeats(Employee e, LocalDate day) {
        return !avoid.isEmpty() && avoid.contains(new PlanGenerator.Placement(e.id(), day));
    }

    List<Employee> employees() {
        return employees;
    }

    /** Score of one person with these filled places (the slots must be sorted by id). */
    PersonScore score(Employee e, List<Slot> slots) {
        List<Object> key = new ArrayList<>(slots.size() + 1);
        key.add(e.id());
        slots.forEach(s -> key.add(s.getId()));
        PersonScore known = cache.get(key);
        if (known != null) {
            return known;
        }
        List<Assignment> entries = new ArrayList<>(fixedOf.getOrDefault(e.id(), List.of()));
        slots.forEach(s -> entries.add(new Assignment(e, s.getDay(), s.getCode().code(), s.buildingFor(e))));
        long hard = 0;
        long ask = 0;
        long soft = 0;
        for (Violation v : checker.check(new Plan(from, to, buildings, List.of(e), entries), perPersonSettings)) {
            if (isQuestion(e, v)) {
                ask++;
            } else if (v.strength() == Strength.HARD) {
                hard++;
            } else {
                Integer weight = weights.apply(v);
                soft += (weight == null ? 1 : weight) * size(e, v, entries);
            }
        }
        PersonScore result = new PersonScore(hard, ask, soft);
        cache.put(key, result);
        return result;
    }

    /**
     * How many times a soft violation counts: 1, except HOURS_NEAR_SOLL = every started hour outside the allowed
     * band, so that each shift moved towards Soll pays off (one violation alone would not show the way).
     */
    private long size(Employee e, Violation v, List<Assignment> entries) {
        if (!v.rule().equals(HoursNearSollRule.HOURS_NEAR_SOLL)) {
            return 1;
        }
        HoursTarget t = perPersonSettings.hoursTargets().get(e.id());
        if (t == null || !t.known() || perPersonSettings.sollDeviation() == null) {
            return 1;
        }
        BigDecimal excess = HoursNearSollRule.excess(t, HoursNearSollRule.ist(entries, t), perPersonSettings.sollDeviation());
        return Math.max(1, excess.setScale(0, RoundingMode.CEILING).longValueExact());
    }

    /**
     * Questions for the PDL (coordinator 2026-11-30): "kann nur" not confirmed yet, and "Gruppe fehlt". Not hard
     * for the planner, but above every soft rule (own score level): such a person is only used when nobody
     * else fits.
     */
    static boolean isQuestion(Employee e, Violation v) {
        return v.rule().equals("GROUP_MISSING")
                || (v.rule().equals("CAN_ONLY") && (e.canOnly() == null || !e.canOnly().confirmed()));
    }
}
