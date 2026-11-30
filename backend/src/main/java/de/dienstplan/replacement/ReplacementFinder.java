package de.dienstplan.replacement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import de.dienstplan.rules.Assignment;
import de.dienstplan.rules.Category;
import de.dienstplan.rules.Employee;
import de.dienstplan.rules.Plan;
import de.dienstplan.rules.QualificationGroup;
import de.dienstplan.rules.RuleChecker;
import de.dienstplan.rules.RuleSettings;
import de.dienstplan.rules.Strength;
import de.dienstplan.rules.Violation;

/**
 * Ersatz finden, pure (no database, no web): for each day a person is absent, who can take that
 * person's shift? Every candidate is tried with the real {@link RuleChecker} on the saved month plus this
 * one change. Only violations the change adds count (the saved plan may already have some).
 * <ul>
 *   <li>Base = the month without the absent person's entries on the absent days (removed, not replaced by an
 *       absence code: nothing about the reason is stored).</li>
 *   <li>Candidate plan = base + the shift for the candidate (same code and station). A plain marker of the
 *       candidate that day (X) is replaced; whole-day entries (Urlaub, WF, ...) stay, so FIXED_ENTRY reports them.
 *       Each day is tried on its own: two days for the same candidate are not checked together.</li>
 *   <li>People not active that day ("Aktiv ab"/"Aktiv bis") are neither candidates nor listed as excluded.</li>
 *   <li>For a weekday shift new WEEKENDS violations are ignored (it cannot make weekends worse; it only ends the
 *       "no care shift in the month" exemption of "min worked").</li>
 *   <li>A new hard violation excludes the candidate. Exceptions: confirmed "kann nur" alone = last resort,
 *       listed last ("nur im Notfall", user decision 2026-11-27); unconfirmed "kann nur" and "Gruppe fehlt"
 *       are questions for the PDL (ASK), not exclusions.</li>
 *   <li>Ranking: last resort after everyone else; first those who make the day's minimum staffing as good as
 *       before the absence (fillsStaffing; "Min Fachkraft is never broken"); then penalty = sum of the new soft
 *       violations × the PDL's weight; then Saldo after the shift closest to 0; then name.</li>
 * </ul>
 */
final class ReplacementFinder {

    enum Kind { OK, MINUS, ASK }

    record Reason(Kind kind, String text) {
    }

    /**
     * @param newSaldo      Saldo of the month as read from the export + the shift's paid hours; null = no balance
     * @param fillsStaffing after the change the day's minimum staffing is as good as before the absence
     * @param lastResort    only "kann nur" (confirmed) is broken: listed last, PDL decides
     */
    record Candidate(Employee employee, int rank, int penalty, BigDecimal newSaldo, boolean fillsStaffing,
                     boolean lastResort, List<Reason> reasons) {
    }

    record Excluded(Employee employee, List<String> reasons) {
    }

    /** @param shift the absent person's shift that day, or null (then {@code note} says why) */
    record DayResult(LocalDate date, Assignment shift, String note, List<Candidate> candidates, List<Excluded> excluded) {
    }

    /**
     * @param month      the saved month plan (every day of the month, all its entries)
     * @param candidates the people to try (without the absent person); each day only those active that day
     * @param weights    the PDL's weight of a soft violation, null = not set
     * @param saldo      Saldo per person for this month as read from the export; missing = unknown
     * @param likes      "lieber" shifts per person; missing = none
     */
    record Input(Plan month, Employee absent, Set<LocalDate> absentDays, List<Employee> candidates, RuleSettings settings,
                 Function<Violation, Integer> weights, Map<UUID, BigDecimal> saldo, Map<UUID, Set<Category>> likes) {
    }

    private static final Set<String> STAFFING = Set.of("MIN_FACHKRAFT", "MIN_STAFF");
    private static final List<Category> CARE = List.of(Category.FRUEH, Category.SPAET, Category.NACHT, Category.GETEILT);
    private static final String[] MONTHS = {"Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August",
            "September", "Oktober", "November", "Dezember"};
    private static final String[] WEEKDAYS = {"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"};

    private final RuleChecker checker = new RuleChecker();

    /** One result per absent day inside the month plan, in date order. */
    List<DayResult> find(Input in) {
        Plan month = in.month();
        List<Violation> original = checker.check(month, in.settings());
        List<Assignment> baseEntries = month.assignments().stream()
                .filter(a -> !(isAbsent(a.employee(), in.absent()) && in.absentDays().contains(a.date()))).toList();
        Plan base = withEntries(month, baseEntries, null);
        List<Violation> baseViolations = checker.check(base, in.settings());

        List<DayResult> results = new ArrayList<>();
        for (LocalDate day : in.absentDays().stream().sorted().toList()) {
            if (day.isBefore(month.from()) || day.isAfter(month.to())) {
                continue;
            }
            List<Assignment> own = month.assignments().stream()
                    .filter(a -> isAbsent(a.employee(), in.absent()) && a.date().equals(day)).toList();
            Optional<Assignment> shift = own.stream().filter(a -> a.code().isWorkingTime()).findFirst();
            if (shift.isEmpty()) {
                String note = own.isEmpty() ? "Kein Dienst eingetragen"
                        : "Kein Dienst (%s)".formatted(own.stream().map(a -> a.code().code()).collect(Collectors.joining(", ")));
                results.add(new DayResult(day, null, note, List.of(), List.of()));
                continue;
            }
            results.add(day(in, base, original, baseViolations, shift.get()));
        }
        return results;
    }

    private DayResult day(Input in, Plan base, List<Violation> original, List<Violation> baseViolations, Assignment shift) {
        LocalDate day = shift.date();
        List<Candidate> candidates = new ArrayList<>();
        List<Excluded> excluded = new ArrayList<>();
        boolean gap = !minus(staffingOn(baseViolations, day), original).isEmpty();

        for (Employee e : in.candidates()) {
            if (!e.isActiveOn(day)) {
                continue; // outside "Aktiv ab"/"Aktiv bis": not part of the home that day, not even listed as excluded
            }
            if (isAbsent(e, in.absent())) {
                continue;
            }
            List<Assignment> ownThatDay = base.assignments().stream()
                    .filter(a -> a.employee().id().equals(e.id()) && a.date().equals(day)).toList();
            Optional<Assignment> working = ownThatDay.stream().filter(a -> a.code().isWorkingTime()).findFirst();
            if (working.isPresent()) {
                excluded.add(new Excluded(e, List.of("Hat am %s schon Dienst %s".formatted(day(day), working.get().code().code()))));
                continue;
            }
            if (shift.code().countsForCare() && (e.qualification() == QualificationGroup.VERWALTUNG
                    || e.qualification() == QualificationGroup.SONSTIGE)) {
                excluded.add(new Excluded(e, List.of("Gruppe %s – zählt nicht für Pflegedienste".formatted(
                        e.qualification() == QualificationGroup.VERWALTUNG ? "Verwaltung" : "Sonstige"))));
                continue;
            }

            List<Assignment> entries = new ArrayList<>(base.assignments());
            entries.removeIf(a -> a.employee().id().equals(e.id()) && a.date().equals(day)
                    && a.code().category() == Category.MARKER && !a.code().blocksDay());
            entries.add(new Assignment(e, day, shift.code(), shift.buildingId()));
            List<Violation> after = checker.check(withEntries(base, entries, e), in.settings());
            List<Violation> added = minus(after, baseViolations).stream()
                    .filter(v -> !(v.rule().equals("WEEKENDS") && !isWeekend(day))).toList();
            List<Violation> remaining = minus(staffingOn(after, day), original);
            evaluate(in, e, shift, added, remaining, gap, candidates, excluded);
        }

        List<Candidate> ranked = candidates.stream().sorted(Comparator
                        .comparing(Candidate::lastResort)
                        .thenComparing(c -> !c.fillsStaffing())
                        .thenComparingInt(Candidate::penalty)
                        .thenComparing(c -> c.newSaldo() == null ? null : c.newSaldo().abs(),
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(c -> c.employee().name()))
                .toList();
        List<Candidate> withRank = new ArrayList<>();
        for (int i = 0; i < ranked.size(); i++) {
            Candidate c = ranked.get(i);
            withRank.add(new Candidate(c.employee(), i + 1, c.penalty(), c.newSaldo(), c.fillsStaffing(), c.lastResort(),
                    c.reasons()));
        }
        excluded.sort(Comparator.comparing(x -> x.employee().name()));
        return new DayResult(day, shift, null, withRank, excluded);
    }

    private static void evaluate(Input in, Employee e, Assignment shift, List<Violation> added, List<Violation> remaining,
                                 boolean gap, List<Candidate> candidates, List<Excluded> excluded) {
        List<String> blocking = new ArrayList<>();
        boolean canOnlyBroken = false;
        Set<Reason> questions = new LinkedHashSet<>();
        List<Reason> minuses = new ArrayList<>();
        int penalty = 0;
        for (Violation v : added) {
            if (v.strength() == Strength.HARD) {
                if (v.rule().equals("CAN_ONLY") && e.canOnly() != null && e.canOnly().confirmed()) {
                    canOnlyBroken = true;
                } else if (v.rule().equals("CAN_ONLY")) {
                    questions.add(new Reason(Kind.ASK, v.hint() != null ? v.hint() : v.message()));
                } else if (v.rule().equals("GROUP_MISSING")) {
                    questions.add(new Reason(Kind.ASK, "Gruppe fehlt – bitte festlegen"));
                } else {
                    blocking.add(v.message());
                }
            } else {
                Integer weight = in.weights().apply(v);
                if (weight == null) {
                    questions.add(new Reason(Kind.ASK, v.message() + " – Gewicht fehlt, bitte unter Regeln festlegen"));
                } else {
                    penalty += weight;
                    minuses.add(new Reason(Kind.MINUS, "%s (weich, Gewicht %d)".formatted(v.message(), weight)));
                }
            }
        }
        if (!blocking.isEmpty()) {
            excluded.add(new Excluded(e, blocking.stream().distinct().toList()));
            return;
        }

        List<Reason> reasons = new ArrayList<>();
        if (canOnlyBroken) {
            reasons.add(new Reason(Kind.ASK, "Kann nur %s – nur im Notfall, PDL entscheidet".formatted(labels(e.canOnly().shifts()))));
        }
        boolean fills = remaining.isEmpty();
        if (gap && fills) {
            reasons.add(new Reason(Kind.OK, "Besetzung wieder erfüllt"));
        }
        remaining.stream().map(v -> new Reason(Kind.MINUS, "Bleibt offen: " + v.message())).distinct().forEach(reasons::add);
        reasons.addAll(minuses);
        reasons.addAll(questions);

        Category category = shift.code().category();
        Set<Category> likes = in.likes().getOrDefault(e.id(), Set.of());
        if (!likes.isEmpty() && CARE.contains(category)) {
            reasons.add(likes.contains(category) ? new Reason(Kind.OK, "Lieber " + category.label)
                    : new Reason(Kind.MINUS, "Lieber " + labels(likes)));
        }

        BigDecimal saldo = in.saldo().get(e.id());
        BigDecimal newSaldo = null;
        if (saldo == null) {
            reasons.add(new Reason(Kind.ASK, "Stundenkonto für %s fehlt – Saldo unbekannt".formatted(month(YearMonth.from(shift.date())))));
        } else {
            newSaldo = saldo.add(shift.code().hours()).setScale(2, RoundingMode.HALF_UP);
            reasons.add(new Reason(newSaldo.signum() > 0 ? Kind.MINUS : Kind.OK, "Saldo danach: " + hours(newSaldo)));
        }
        if (minuses.isEmpty() && questions.isEmpty() && remaining.isEmpty() && !canOnlyBroken) {
            reasons.addFirst(new Reason(Kind.OK, "Keine Regel verletzt"));
        }
        candidates.add(new Candidate(e, 0, penalty, newSaldo, fills, canOnlyBroken, List.copyOf(reasons)));
    }

    /**
     * A shift on a weekday cannot make anyone's weekends worse; a new WEEKENDS violation then only means the
     * candidate had no care shift in the month before (exemption of "min worked"), so it is not counted.
     */
    private static boolean isWeekend(LocalDate day) {
        return day.getDayOfWeek() == java.time.DayOfWeek.SATURDAY || day.getDayOfWeek() == java.time.DayOfWeek.SUNDAY;
    }

    private static boolean isAbsent(Employee e, Employee absent) {
        return e.id().equals(absent.id());
    }

    /** The plan with other entries; its people = everyone with an entry, plus {@code extra}. */
    private static Plan withEntries(Plan plan, List<Assignment> entries, Employee extra) {
        Map<UUID, Employee> people = new java.util.LinkedHashMap<>();
        plan.employees().forEach(e -> people.put(e.id(), e));
        entries.forEach(a -> people.putIfAbsent(a.employee().id(), a.employee()));
        if (extra != null) {
            people.putIfAbsent(extra.id(), extra);
        }
        return new Plan(plan.from(), plan.to(), plan.buildings(), List.copyOf(people.values()), entries);
    }

    private static List<Violation> staffingOn(List<Violation> violations, LocalDate day) {
        return violations.stream()
                .filter(v -> v.strength() == Strength.HARD && STAFFING.contains(v.rule()) && v.date().equals(day)).toList();
    }

    /** a without b, counting duplicates (same rule, day, person, station and text). */
    static List<Violation> minus(List<Violation> a, List<Violation> b) {
        Map<List<Object>, Integer> left = new HashMap<>();
        b.forEach(v -> left.merge(key(v), 1, Integer::sum));
        List<Violation> result = new ArrayList<>();
        for (Violation v : a) {
            List<Object> k = key(v);
            int n = left.getOrDefault(k, 0);
            if (n > 0) {
                left.put(k, n - 1);
            } else {
                result.add(v);
            }
        }
        return result;
    }

    private static List<Object> key(Violation v) {
        return java.util.Arrays.asList(v.rule(), v.date(), v.employeeId(), v.buildingId(), v.message());
    }

    /** "Früh und Spät", in the order Früh, Spät, Nacht, Geteilt. */
    private static String labels(Set<Category> shifts) {
        EnumSet<Category> set = EnumSet.noneOf(Category.class);
        set.addAll(shifts);
        return CARE.stream().filter(set::contains).map(c -> c.label).collect(Collectors.joining(" und "));
    }

    /** -3.5 -> "-3,50 h", 4.25 -> "+4,25 h", 0 -> "0,00 h". */
    static String hours(BigDecimal value) {
        String text = value.setScale(2, RoundingMode.HALF_UP).abs().toPlainString().replace('.', ',') + " h";
        return value.signum() > 0 ? "+" + text : value.signum() < 0 ? "-" + text : text;
    }

    /** "Do 17.12." */
    static String day(LocalDate date) {
        return "%s %02d.%02d.".formatted(WEEKDAYS[date.getDayOfWeek().getValue() - 1], date.getDayOfMonth(), date.getMonthValue());
    }

    static String month(YearMonth month) {
        return MONTHS[month.getMonthValue() - 1] + " " + month.getYear();
    }
}
