package de.dienstplan.rules;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Formatting for messages: "Mi 02.12.", "9,25 h". */
final class GermanText {

    private static final String[] WEEKDAYS = {"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"};

    static String day(LocalDate date) {
        return "%s %02d.%02d.".formatted(WEEKDAYS[date.getDayOfWeek().getValue() - 1],
                date.getDayOfMonth(), date.getMonthValue());
    }

    /** 9.25 -> "9,25 h", 10.0 -> "10 h", 9.5 -> "9,5 h". */
    static String hours(double hours) {
        BigDecimal value = BigDecimal.valueOf(hours).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
        return value.toPlainString().replace('.', ',') + " h";
    }

    private static final String[] WEEKDAYS_LONG = {"Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag",
            "Samstag", "Sonntag"};
    private static final String[] MONTHS = {"Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August",
            "September", "Oktober", "November", "Dezember"};

    /** "Mittwoch". */
    static String weekday(java.time.DayOfWeek day) {
        return WEEKDAYS_LONG[day.getValue() - 1];
    }

    /** "Dezember 2026". */
    static String month(java.time.YearMonth month) {
        return MONTHS[month.getMonthValue() - 1] + " " + month.getYear();
    }

    /** "Mo 07.12. – So 13.12." */
    static String range(LocalDate from, LocalDate to) {
        return day(from) + " – " + day(to);
    }

    private GermanText() {
    }
}
