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

    private GermanText() {
    }
}
