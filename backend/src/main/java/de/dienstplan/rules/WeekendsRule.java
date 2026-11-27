package de.dienstplan.rules;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * WEEKENDS (user decision 2026-11-27): per care worker and month at least N free and at least M worked
 * weekends (RuleSettings minFreeWeekends / minWorkedWeekends, default 1 and 1). Definitions (coordinator
 * choices, the user may change them):
 * <ul>
 *   <li>Weekend = Saturday + the following Sunday; it belongs to the month of its Saturday.</li>
 *   <li>Worked = an entry with working time (paid hours) on Saturday or Sunday; a shift counts on the
 *       day it starts (a Friday night does not make the weekend worked).</li>
 *   <li>Free = no working time on both days (Urlaub, X, WF count as free).</li>
 *   <li>Care worker = group FACHKRAFT, HELFER or AZUBI. VERWALTUNG, SONSTIGE and "Gruppe fehlt" are not checked.</li>
 *   <li>"Min worked" is not reported when the person has no care shift in the month, or has a whole-day
 *       entry (blocksDay: Urlaub, Krank, Schule) on every weekend day of the month in the plan.</li>
 *   <li>A month is checked only when the plan contains all its Saturdays (a one-week plan says nothing
 *       about the month). A Sunday after the plan's end is not known and counts as not worked.</li>
 * </ul>
 */
final class WeekendsRule implements Rule {

    static final String TYPE = "WEEKENDS";

    private static final Set<QualificationGroup> CARE_WORKERS =
            EnumSet.of(QualificationGroup.FACHKRAFT, QualificationGroup.HELFER, QualificationGroup.AZUBI);

    @Override
    public List<Violation> check(Plan plan, RuleSettings settings) {
        List<YearMonth> months = completeMonths(plan);
        List<Violation> result = new ArrayList<>();
        for (Employee e : plan.employees()) {
            if (e.qualification() == null || !CARE_WORKERS.contains(e.qualification())) {
                continue;
            }
            Map<LocalDate, List<Assignment>> days = plan.assignmentsOf(e).stream()
                    .collect(Collectors.groupingBy(Assignment::date));
            for (YearMonth month : months) {
                check(plan, settings, e, month, days, result);
            }
        }
        return result;
    }

    private static void check(Plan plan, RuleSettings settings, Employee e, YearMonth month,
                              Map<LocalDate, List<Assignment>> days, List<Violation> result) {
        List<LocalDate> saturdays = saturdays(month);
        int worked = 0;
        boolean couldWork = false;
        for (LocalDate saturday : saturdays) {
            List<Assignment> sat = days.getOrDefault(saturday, List.of());
            List<Assignment> sun = days.getOrDefault(saturday.plusDays(1), List.of());
            if (isWorking(sat) || isWorking(sun)) {
                worked++;
            }
            boolean sundayInPlan = !saturday.plusDays(1).isAfter(plan.to());
            if (!blocksDay(sat) || (sundayInPlan && !blocksDay(sun))) {
                couldWork = true;
            }
        }
        int total = saturdays.size();
        int free = total - worked;
        LocalDate first = saturdays.getFirst();

        if (free < settings.minFreeWeekends()) {
            result.add(violation(e, first, "%s: im %s %s (%d von %d gearbeitet), mindestens %d".formatted(e.name(),
                    GermanText.month(month), count(free, "kein freies Wochenende", "freies Wochenende", "freie Wochenenden"),
                    worked, total, settings.minFreeWeekends())));
        }
        boolean hasCareShift = days.entrySet().stream()
                .filter(d -> YearMonth.from(d.getKey()).equals(month))
                .flatMap(d -> d.getValue().stream())
                .anyMatch(a -> a.code().countsForCare() && a.code().isWorkingTime());
        if (worked < settings.minWorkedWeekends() && hasCareShift && couldWork) {
            result.add(violation(e, first, "%s: im %s %s (%d von %d frei), mindestens %d".formatted(e.name(),
                    GermanText.month(month), count(worked, "kein Wochenende gearbeitet", "Wochenende gearbeitet",
                            "Wochenenden gearbeitet"), free, total, settings.minWorkedWeekends())));
        }
    }

    /** 0 -> "kein freies Wochenende", 1 -> "nur 1 freies Wochenende", 2 -> "nur 2 freie Wochenenden". */
    private static String count(int n, String none, String one, String many) {
        return n == 0 ? none : "nur %d %s".formatted(n, n == 1 ? one : many);
    }

    /** Months whose Saturdays all lie in the plan. */
    private static List<YearMonth> completeMonths(Plan plan) {
        List<YearMonth> result = new ArrayList<>();
        for (YearMonth m = YearMonth.from(plan.from()); !m.isAfter(YearMonth.from(plan.to())); m = m.plusMonths(1)) {
            List<LocalDate> saturdays = saturdays(m);
            if (!saturdays.getFirst().isBefore(plan.from()) && !saturdays.getLast().isAfter(plan.to())) {
                result.add(m);
            }
        }
        return result;
    }

    private static List<LocalDate> saturdays(YearMonth month) {
        List<LocalDate> result = new ArrayList<>();
        LocalDate day = month.atDay(1).with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
        while (YearMonth.from(day).equals(month)) {
            result.add(day);
            day = day.plusWeeks(1);
        }
        return result;
    }

    private static boolean isWorking(List<Assignment> entries) {
        return entries.stream().anyMatch(a -> a.code().isWorkingTime());
    }

    private static boolean blocksDay(List<Assignment> entries) {
        return entries.stream().anyMatch(a -> a.code().blocksDay());
    }

    private static Violation violation(Employee e, LocalDate date, String message) {
        return new Violation(TYPE, Strength.HARD, date, e.id(), e.homeBuildingId(), message);
    }
}
