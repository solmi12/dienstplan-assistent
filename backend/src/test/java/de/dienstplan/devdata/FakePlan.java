package de.dienstplan.devdata;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/** One month: an entry per worker and day. Soll / Ist / Saldo are derived from the entries. */
final class FakePlan {

    private static final String[] WEEKDAYS = {"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"};

    private final YearMonth month;
    private final List<Worker> workers;
    private final Map<Integer, Entry[]> entries = new LinkedHashMap<>();

    FakePlan(YearMonth month, List<Worker> workers) {
        this.month = month;
        this.workers = List.copyOf(workers);
        for (Worker w : workers) {
            entries.put(w.id(), new Entry[month.lengthOfMonth()]);
        }
    }

    YearMonth month() {
        return month;
    }

    List<Worker> workers() {
        return workers;
    }

    List<LocalDate> days() {
        return IntStream.rangeClosed(1, month.lengthOfMonth()).mapToObj(month::atDay).toList();
    }

    /** The entry, or null if empty or the day is outside this month. */
    Entry get(Worker worker, LocalDate day) {
        return YearMonth.from(day).equals(month) ? entries.get(worker.id())[day.getDayOfMonth() - 1] : null;
    }

    void set(Worker worker, LocalDate day, Entry entry) {
        entries.get(worker.id())[day.getDayOfMonth() - 1] = entry;
    }

    FakePlan copy() {
        FakePlan copy = new FakePlan(month, workers);
        entries.forEach((id, row) -> copy.entries.put(id, row.clone()));
        return copy;
    }

    /** Monthly target: daily target (weekly hours / 5) for every Monday to Friday. */
    double sollHours(Worker worker) {
        long weekdays = days().stream().filter(d -> !isWeekend(d)).count();
        return worker.dailyTargetHours() * weekdays;
    }

    double istHours(Worker worker) {
        return days().stream()
                .map(d -> get(worker, d))
                .filter(e -> e != null)
                .mapToDouble(e -> e.code().paidHours(worker))
                .sum();
    }

    double saldo(Worker worker) {
        return worker.saldoCarryOver() + istHours(worker) - sollHours(worker);
    }

    static boolean isWeekend(LocalDate day) {
        return day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY;
    }

    static String weekdayShort(LocalDate day) {
        return WEEKDAYS[day.getDayOfWeek().getValue() - 1];
    }

    /** e.g. "Do 03.12." */
    static String dayLabel(LocalDate day) {
        return "%s %02d.%02d.".formatted(weekdayShort(day), day.getDayOfMonth(), day.getMonthValue());
    }
}
