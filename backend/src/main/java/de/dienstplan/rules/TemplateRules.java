package de.dienstplan.rules;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Runs every {@link TemplateRule} the PDL added. Only the plan's days are known: a row of days that
 * started in the month before is counted from the plan's first day.
 * <ul>
 *   <li>Working day = an entry with working time (times and paid hours).</li>
 *   <li>Night = a care code of category NACHT; it counts on the day it starts.</li>
 * </ul>
 */
final class TemplateRules implements Rule {

    @Override
    public List<Violation> check(Plan plan, RuleSettings settings) {
        List<Violation> violations = new ArrayList<>();
        for (TemplateRule rule : settings.templateRules()) {
            for (Employee e : plan.employees()) {
                if (rule.appliesTo(e)) {
                    violations.addAll(check(rule, e, byDay(plan.assignmentsOf(e))));
                }
            }
        }
        return violations;
    }

    private static List<Violation> check(TemplateRule rule, Employee e, Map<LocalDate, List<Assignment>> days) {
        return switch (rule) {
            case TemplateRule.MaxDaysInRow r -> tooLongRows(r, e, days, TemplateRules::isWorking, r.days(), "Tage");
            case TemplateRule.MaxNightsInRow r -> tooLongRows(r, e, days, TemplateRules::isNight, r.nights(), "Nächte");
            case TemplateRule.MaxWeekendsPerMonth r -> weekends(r, e, days);
            case TemplateRule.NeverOnWeekdays r -> neverOn(r, e, days);
            case TemplateRule.NotNextDay r -> notNextDay(r, e, days);
            case TemplateRule.FreeDaysAfterNights r -> freeAfterNights(r, e, days);
        };
    }

    /** One violation per row that is too long, dated on the first day over the limit. */
    private static List<Violation> tooLongRows(TemplateRule rule, Employee e, Map<LocalDate, List<Assignment>> days,
                                               Predicate<List<Assignment>> counts, int max, String unit) {
        List<Violation> result = new ArrayList<>();
        List<LocalDate> row = new ArrayList<>();
        for (LocalDate day : sortedDays(days)) {
            if (!counts.test(days.get(day))) {
                continue;
            }
            if (!row.isEmpty() && !row.getLast().plusDays(1).equals(day)) {
                addIfTooLong(result, rule, e, row, max, unit);
                row.clear();
            }
            row.add(day);
        }
        addIfTooLong(result, rule, e, row, max, unit);
        return result;
    }

    private static void addIfTooLong(List<Violation> result, TemplateRule rule, Employee e, List<LocalDate> row,
                                     int max, String unit) {
        if (row.size() > max) {
            result.add(violation(rule, e, row.get(max), "%s: %d %s am Stück (%s), höchstens %d".formatted(
                    e.name(), row.size(), unit, GermanText.range(row.getFirst(), row.getLast()), max)));
        }
    }

    private static List<Violation> weekends(TemplateRule.MaxWeekendsPerMonth r, Employee e,
                                            Map<LocalDate, List<Assignment>> days) {
        // worked weekends by month, each weekend named by its Saturday
        Map<YearMonth, List<LocalDate>> worked = new TreeMap<>();
        for (LocalDate day : sortedDays(days)) {
            if (isWorking(days.get(day)) && isWeekend(day)) {
                LocalDate saturday = day.getDayOfWeek() == DayOfWeek.SATURDAY ? day : day.minusDays(1);
                List<LocalDate> list = worked.computeIfAbsent(YearMonth.from(saturday), m -> new ArrayList<>());
                if (!list.contains(saturday)) {
                    list.add(saturday);
                }
            }
        }
        List<Violation> result = new ArrayList<>();
        worked.forEach((month, saturdays) -> {
            if (saturdays.size() > r.weekends()) {
                result.add(violation(r, e, saturdays.get(r.weekends()),
                        "%s: %d Wochenenden im %s gearbeitet, höchstens %d".formatted(
                                e.name(), saturdays.size(), GermanText.month(month), r.weekends())));
            }
        });
        return result;
    }

    private static List<Violation> neverOn(TemplateRule.NeverOnWeekdays r, Employee e,
                                           Map<LocalDate, List<Assignment>> days) {
        List<Violation> result = new ArrayList<>();
        for (LocalDate day : sortedDays(days)) {
            Optional<Assignment> work = days.get(day).stream().filter(a -> a.code().isWorkingTime()).findFirst();
            if (work.isPresent() && r.weekdays().contains(day.getDayOfWeek())) {
                result.add(violation(r, e, day, "%s: %s am %s, arbeitet nie am %s".formatted(e.name(),
                        work.get().code().code(), GermanText.day(day), GermanText.weekday(day.getDayOfWeek()))));
            }
        }
        return result;
    }

    private static List<Violation> notNextDay(TemplateRule.NotNextDay r, Employee e,
                                              Map<LocalDate, List<Assignment>> days) {
        List<Violation> result = new ArrayList<>();
        for (LocalDate day : sortedDays(days)) {
            Optional<Assignment> first = shiftOf(days.get(day), r.after());
            Optional<Assignment> next = shiftOf(days.getOrDefault(day.plusDays(1), List.of()), r.next());
            if (first.isPresent() && next.isPresent()) {
                result.add(violation(r, e, day.plusDays(1), "%s: %s (%s) am %s direkt nach %s (%s) am %s".formatted(
                        e.name(), r.next().label, next.get().code().code(), GermanText.day(day.plusDays(1)),
                        r.after().label, first.get().code().code(), GermanText.day(day))));
            }
        }
        return result;
    }

    private static List<Violation> freeAfterNights(TemplateRule.FreeDaysAfterNights r, Employee e,
                                                   Map<LocalDate, List<Assignment>> days) {
        List<Violation> result = new ArrayList<>();
        List<LocalDate> sorted = sortedDays(days);
        for (LocalDate day : sorted) {
            boolean lastNight = isNight(days.get(day)) && !isNight(days.getOrDefault(day.plusDays(1), List.of()));
            if (!lastNight) {
                continue;
            }
            Optional<LocalDate> nextWork = sorted.stream()
                    .filter(d -> d.isAfter(day) && isWorking(days.get(d))).findFirst();
            if (nextWork.isEmpty()) {
                continue;
            }
            int free = (int) (nextWork.get().toEpochDay() - day.toEpochDay() - 1);
            if (free < r.days()) {
                Assignment work = days.get(nextWork.get()).stream().filter(a -> a.code().isWorkingTime()).findFirst()
                        .orElseThrow();
                result.add(violation(r, e, nextWork.get(),
                        "%s: nach Nachtdiensten bis %s nur %d %s vor %s am %s, mindestens %d".formatted(e.name(),
                                GermanText.day(day), free, free == 1 ? "freier Tag" : "freie Tage",
                                work.code().code(), GermanText.day(nextWork.get()), r.days())));
            }
        }
        return result;
    }

    // ---- helpers ----

    private static Violation violation(TemplateRule rule, Employee e, LocalDate day, String message) {
        return new Violation(rule.template(), rule.strength(), day, e.id(), null, message);
    }

    private static Map<LocalDate, List<Assignment>> byDay(List<Assignment> assignments) {
        return assignments.stream().collect(Collectors.groupingBy(Assignment::date, TreeMap::new, Collectors.toList()));
    }

    private static List<LocalDate> sortedDays(Map<LocalDate, List<Assignment>> days) {
        return days.keySet().stream().sorted(Comparator.naturalOrder()).toList();
    }

    private static boolean isWorking(List<Assignment> entries) {
        return entries.stream().anyMatch(a -> a.code().isWorkingTime());
    }

    private static boolean isNight(List<Assignment> entries) {
        return entries.stream().anyMatch(a -> a.code().countsForCare() && a.code().category() == Category.NACHT);
    }

    private static Optional<Assignment> shiftOf(List<Assignment> entries, Category category) {
        return entries.stream().filter(a -> a.code().countsForCare() && a.code().category() == category).findFirst();
    }

    private static boolean isWeekend(LocalDate day) {
        return day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY;
    }
}
