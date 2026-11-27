package de.dienstplan.devdata;

import static de.dienstplan.devdata.CsvLegend.*;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Builds one clean month for the fake home: every hard rule holds (staffing, Fachkraft,
 * 11 h rest, qualification, building, at least 1 free and 1 worked weekend per care worker). Same month + seed always gives the same plan.
 *
 * <p>Simple greedy planner, good enough for test data. The real planner (Timefold) comes in M6.
 */
final class FakeDataGenerator {

    private static final int MAX_DAYS_IN_ROW = 6;
    private static final int MAX_NIGHTS_IN_ROW = 4;
    private static final double MAX_HOURS_OVER_SOLL = 8;

    /** One place to fill. {@code building == null} means "the worker's home building" (NFK). */
    private record Slot(ShiftCode code, Building building, boolean needsFachkraft) {
    }

    private final FakePlan plan;
    private final Random random;
    private final long seed;

    private FakeDataGenerator(YearMonth month, long seed) {
        this.plan = new FakePlan(month, FakeWorkers.ALL);
        this.random = new Random(seed);
        this.seed = seed;
    }

    /** Greedy without backtracking: if a month cannot be filled, try again with a derived seed (still deterministic). */
    private static final int ATTEMPTS = 20;

    static FakePlan generate(YearMonth month, long seed) {
        IllegalStateException last = null;
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            try {
                return generateOnce(month, attempt == 0 ? seed : seed * 1_000 + attempt);
            } catch (IllegalStateException e) {
                last = e;
            }
        }
        throw last;
    }

    private static FakePlan generateOnce(YearMonth month, long seed) {
        FakeDataGenerator generator = new FakeDataGenerator(month, seed);
        generator.addFixedEntries();
        generator.reserveFreeWeekends();
        generator.fillCareShifts();
        generator.topUpTowardsSoll();
        generator.fillRestWithFree();
        return generator.plan;
    }

    // ---- 1. fixed entries and wishes -------------------------------------------------------

    private void addFixedEntries() {
        List<LocalDate> days = plan.days();
        int length = days.size();

        // Urlaub: 7-13 calendar days for six day workers (3 Altbau, 3 Neubau); weekends inside are free.
        for (int id : new int[] {5, 17, 20, 9, 21, 24}) {
            int start = 1 + random.nextInt(length - 12);
            int duration = 7 + random.nextInt(7);
            for (int d = start; d < start + duration && d <= length; d++) {
                LocalDate day = plan.month().atDay(d);
                plan.set(FakeWorkers.byId(id), day, Entry.fixed(FakePlan.isWeekend(day) ? X : UR));
            }
        }

        // Berufsschule: one week per Azubi (2nd and 3rd Monday of the month).
        List<LocalDate> mondays = days.stream().filter(d -> d.getDayOfWeek() == DayOfWeek.MONDAY).toList();
        int[] azubis = {29, 30};
        for (int i = 0; i < azubis.length && i + 1 < mondays.size(); i++) {
            LocalDate monday = mondays.get(i + 1);
            for (int d = 0; d < 5; d++) {
                setIfEmpty(FakeWorkers.byId(azubis[i]), monday.plusDays(d), Entry.fixed(ABS));
            }
        }

        // Fortbildung: one day each for two workers.
        setIfEmpty(FakeWorkers.byId(7), nth(DayOfWeek.WEDNESDAY, 2), Entry.fixed(FW));
        setIfEmpty(FakeWorkers.byId(22), nth(DayOfWeek.THURSDAY, 3), Entry.fixed(FW));

        // Administration (test choice): PDL every weekday, stellv. PDL Mon/Wed (A3) and Fri (QB), WBL on Tuesday.
        for (LocalDate day : days) {
            DayOfWeek dow = day.getDayOfWeek();
            if (FakePlan.isWeekend(day)) {
                continue;
            }
            for (Worker w : plan.workers()) {
                ShiftCode admin = switch (w.qualification()) {
                    case PDL -> A3;
                    case STELLV_PDL -> dow == DayOfWeek.MONDAY || dow == DayOfWeek.WEDNESDAY ? A3
                            : dow == DayOfWeek.FRIDAY ? QB : null;
                    case WBL -> dow == DayOfWeek.TUESDAY ? A3 : null;
                    default -> null;
                };
                if (admin != null) {
                    setIfEmpty(w, day, Entry.planned(admin, null));
                }
            }
        }

        // Wunschfrei: 1-2 wishes per care worker (a soft rule, so not locked).
        for (Worker w : plan.workers()) {
            if (w.duty() == Worker.Duty.ADMIN_ONLY) {
                continue;
            }
            int wishes = 1 + random.nextInt(2);
            for (int i = 0; i < wishes; i++) {
                setIfEmpty(w, days.get(random.nextInt(length)), Entry.planned(WF, null));
            }
        }
    }

    private LocalDate nth(DayOfWeek dayOfWeek, int n) {
        return plan.days().stream().filter(d -> d.getDayOfWeek() == dayOfWeek).skip(n - 1).findFirst().orElseThrow();
    }

    private void setIfEmpty(Worker w, LocalDate day, Entry entry) {
        if (plan.get(w, day) == null && isInMonth(day)) {
            plan.set(w, day, entry);
        }
    }

    private boolean isInMonth(LocalDate day) {
        return YearMonth.from(day).equals(plan.month());
    }

    // ---- 1b. one free weekend per care worker (rule WEEKENDS, default 1 free + 1 worked) ----

    /**
     * Weekends whose Saturday is in this month. A worker who has no free weekend yet (Urlaub weekends are
     * free) gets the weekend where the fewest people of the same kind (day/night, Fachkraft or not, home
     * building) are off already, so each weekend keeps enough people for the staffing.
     */
    private void reserveFreeWeekends() {
        List<LocalDate> saturdays = plan.days().stream().filter(d -> d.getDayOfWeek() == DayOfWeek.SATURDAY).toList();
        for (Worker w : plan.workers()) {
            if (w.duty() == Worker.Duty.ADMIN_ONLY
                    || saturdays.stream().anyMatch(sat -> isFreeWeekend(w, sat))) {
                continue;
            }
            LocalDate best = null;
            long fewestOff = Long.MAX_VALUE;
            for (LocalDate sat : saturdays) {
                long off = plan.workers().stream().filter(o -> o != w && sameKind(o, w)
                        && (plan.get(o, sat) != null || plan.get(o, sat.plusDays(1)) != null)).count();
                if (off < fewestOff) {
                    fewestOff = off;
                    best = sat;
                }
            }
            setIfEmpty(w, best, Entry.planned(X, null));
            setIfEmpty(w, best.plusDays(1), Entry.planned(X, null));
        }
    }

    private boolean isFreeWeekend(Worker w, LocalDate sat) {
        return isFixedFree(plan.get(w, sat)) && (isFixedFree(plan.get(w, sat.plusDays(1))) || !isInMonth(sat.plusDays(1)));
    }

    private static boolean sameKind(Worker a, Worker b) {
        return a.duty() == b.duty() && a.isFachkraft() == b.isFachkraft() && a.home() == b.home();
    }

    /** Set already and no working time (Urlaub, X, WF, Schule without hours, ...). */
    private static boolean isFixedFree(Entry e) {
        return e != null && !e.code().isWorkingTime();
    }

    private boolean hasWorkedWeekend(Worker w) {
        return plan.days().stream().anyMatch(d -> FakePlan.isWeekend(d) && isWorking(plan.get(w, d)));
    }

    // ---- 2. care shifts ---------------------------------------------------------------------

    private void fillCareShifts() {
        for (LocalDate day : plan.days()) {
            for (Slot slot : slotsFor(day)) {
                Worker chosen = bestWorkerFor(slot, day);
                if (chosen == null) {
                    throw new IllegalStateException("No allowed worker for %s on %s (seed %d)"
                            .formatted(slot, day, seed));
                }
                Building building = slot.building() != null ? slot.building() : chosen.home();
                plan.set(chosen, day, Entry.planned(slot.code(), building));
            }
        }
    }

    /**
     * Like a real PDL: after the minimum is covered, give workers who are still below their Soll
     * extra shifts (at most one more Früh and one more Spät per building and day), never above Soll.
     */
    private void topUpTowardsSoll() {
        for (LocalDate day : plan.days()) {
            for (Building b : Building.values()) {
                for (ShiftCode code : new ShiftCode[] {F6, S}) {
                    Slot extra = new Slot(code, b, false);
                    Worker best = null;
                    double bestScore = Double.MAX_VALUE;
                    for (Worker w : plan.workers()) {
                        boolean fitsSoll = plan.istHours(w) + code.paidHours() <= plan.sollHours(w);
                        if (fitsSoll && isAllowed(w, extra, day)) {
                            double score = score(w, extra, day);
                            if (score < bestScore) {
                                bestScore = score;
                                best = w;
                            }
                        }
                    }
                    if (best != null) {
                        plan.set(best, day, Entry.planned(code, b));
                    }
                }
            }
        }
    }

    /** Slots matching {@link FakeStaffing}: hardest first (night, then one Fachkraft per shift). */
    private List<Slot> slotsFor(LocalDate day) {
        boolean weekend = FakePlan.isWeekend(day);
        List<Slot> slots = new ArrayList<>();
        slots.add(new Slot(NFK, null, true));
        slots.add(new Slot(N, Building.AB, false));
        slots.add(new Slot(N, Building.NB, false));
        for (Building b : Building.values()) {
            slots.add(new Slot(F6, b, true));
            slots.add(new Slot(S, b, true));
        }
        for (Building b : Building.values()) {
            slots.add(new Slot(F6, b, false));
            slots.add(new Slot(weekend ? F6 : F1, b, false));
            slots.add(new Slot(SLA, b, false));
        }
        return slots;
    }

    private Worker bestWorkerFor(Slot slot, LocalDate day) {
        Worker best = null;
        double bestScore = Double.MAX_VALUE;
        for (Worker w : plan.workers()) {
            if (!isAllowed(w, slot, day)) {
                continue;
            }
            double score = score(w, slot, day);
            if (score < bestScore) {
                bestScore = score;
                best = w;
            }
        }
        return best;
    }

    private boolean isAllowed(Worker w, Slot slot, LocalDate day) {
        boolean night = slot.code().category() == ShiftCategory.NACHT;
        Building building = slot.building() != null ? slot.building() : w.home();
        Entry candidate = Entry.planned(slot.code(), building);
        Double restBefore = PlanCheck.restHours(plan.get(w, day.minusDays(1)), day.minusDays(1), candidate, day);
        Double restAfter = PlanCheck.restHours(candidate, day, plan.get(w, day.plusDays(1)), day.plusDays(1));
        int daysInRow = workingDaysBefore(w, day) + 1 + workingDaysAfter(w, day);

        return plan.get(w, day) == null
                && w.duty() == (night ? Worker.Duty.NIGHT : Worker.Duty.DAY)
                && (!slot.needsFachkraft() || w.isFachkraft())
                && w.buildings().contains(building)
                && (restBefore == null || restBefore >= PlanCheck.MIN_REST_HOURS)
                && (restAfter == null || restAfter >= PlanCheck.MIN_REST_HOURS)
                && daysInRow <= (night ? MAX_NIGHTS_IN_ROW : MAX_DAYS_IN_ROW)
                && plan.istHours(w) + slot.code().paidHours() <= plan.sollHours(w) + MAX_HOURS_OVER_SOLL;
    }

    /** Lower is better: furthest from Soll first, home building, blocks of the same shift, a bit of chance. */
    private double score(Worker w, Slot slot, LocalDate day) {
        double soll = plan.sollHours(w);
        double score = -100 * (soll - plan.istHours(w)) / soll;
        Building building = slot.building() != null ? slot.building() : w.home();
        if (building != w.home()) {
            score += 15;
        }
        if (!slot.needsFachkraft() && w.isFachkraft()) {
            score += 10; // keep Fachkräfte for the slots that need them
        }
        Entry yesterday = plan.get(w, day.minusDays(1));
        if (yesterday != null && yesterday.code().category() == slot.code().category()) {
            score -= 8;
        }
        if (FakePlan.isWeekend(day) && !hasWorkedWeekend(w)) {
            score -= 50; // everyone works at least one weekend (rule WEEKENDS)
        }
        return score + random.nextDouble() * 6;
    }

    private int workingDaysBefore(Worker w, LocalDate day) {
        int count = 0;
        for (LocalDate d = day.minusDays(1); isWorking(plan.get(w, d)); d = d.minusDays(1)) {
            count++;
        }
        return count;
    }

    private int workingDaysAfter(Worker w, LocalDate day) {
        int count = 0;
        for (LocalDate d = day.plusDays(1); isWorking(plan.get(w, d)); d = d.plusDays(1)) {
            count++;
        }
        return count;
    }

    private static boolean isWorking(Entry e) {
        return e != null && e.code().isWorkingTime();
    }

    // ---- 3. everything else is free ---------------------------------------------------------

    private void fillRestWithFree() {
        for (Worker w : plan.workers()) {
            for (LocalDate day : plan.days()) {
                if (plan.get(w, day) == null) {
                    plan.set(w, day, Entry.planned(X, null));
                }
            }
        }
    }
}
