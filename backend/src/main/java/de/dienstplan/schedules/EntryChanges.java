package de.dienstplan.schedules;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Plan editing, pure: which code version goes on which day. The PDL picks a code (any version of it);
 * each day gets the version of that code valid on that day, so a code changed mid-month is still right.
 * All problems are collected; with any problem nothing is changed.
 */
final class EntryChanges {

    /** One version of a shift code. @param active false = retired */
    record Version(UUID id, String code, LocalDate validFrom, LocalDate validTo, boolean active) {

        boolean validOn(LocalDate day) {
            return active && !day.isBefore(validFrom) && (validTo == null || !day.isAfter(validTo));
        }
    }

    /** @param version null = clear the day */
    record Change(LocalDate date, Version version) {
    }

    /** @param index position in the request's dates list (field dates[index]) */
    record Problem(int index, String message) {
    }

    record Result(List<Change> changes, List<Problem> problems) {
    }

    private static final String[] MONTHS = {"Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August",
            "September", "Oktober", "November", "Dezember"};

    private EntryChanges() {
    }

    /**
     * @param chosen   the version the PDL picked, or null = clear
     * @param versions every version of the chosen code (ignored when clearing)
     */
    static Result plan(YearMonth month, List<LocalDate> dates, Version chosen, List<Version> versions) {
        List<Problem> problems = new ArrayList<>();
        List<Change> changes = new ArrayList<>();
        for (int i = 0; i < dates.size(); i++) {
            LocalDate day = dates.get(i);
            if (!YearMonth.from(day).equals(month)) {
                problems.add(new Problem(i, "%s liegt nicht im %s".formatted(german(day), monthName(month))));
                continue;
            }
            if (changes.stream().anyMatch(c -> c.date().equals(day))) {
                continue;
            }
            if (chosen == null) {
                changes.add(new Change(day, null));
                continue;
            }
            Version valid = versions.stream().filter(v -> v.validOn(day)).findFirst().orElse(null);
            if (valid == null) {
                problems.add(new Problem(i, "%s gibt es am %s nicht (mehr)".formatted(chosen.code(), german(day))));
            } else {
                changes.add(new Change(day, valid));
            }
        }
        changes.sort(java.util.Comparator.comparing(Change::date));
        return problems.isEmpty() ? new Result(changes, List.of()) : new Result(List.of(), problems);
    }

    static String german(LocalDate day) {
        return "%02d.%02d.%d".formatted(day.getDayOfMonth(), day.getMonthValue(), day.getYear());
    }

    static String monthName(YearMonth month) {
        return MONTHS[month.getMonthValue() - 1] + " " + month.getYear();
    }
}
