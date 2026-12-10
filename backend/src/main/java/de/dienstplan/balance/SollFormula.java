package de.dienstplan.balance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;

/**
 * Plain ways to get a month's Soll from the contract hours, tried against the imported Soll values (never chosen
 * without the PDL). Results are rounded to 2 decimals like the export. No public holidays: they are not known to
 * the app (a formula that misses only holiday months shows those months as not matching).
 */
public enum SollFormula {

    WEEKDAYS(Period.WOCHE, "Wochenstunden ÷ 5 × Werktage Mo–Fr des Monats"),
    MON_TO_SAT(Period.WOCHE, "Wochenstunden ÷ 6 × Tage Mo–Sa des Monats"),
    CALENDAR_DAYS(Period.WOCHE, "Wochenstunden ÷ 7 × Kalendertage des Monats"),
    AVERAGE_WEEKS(Period.WOCHE, "Wochenstunden × 13 ÷ 3 (Ø 4,33 Wochen je Monat)"),
    FOUR_WEEKS(Period.WOCHE, "Wochenstunden × 4"),
    YEAR_TWELFTH(Period.JAHR, "Jahresstunden ÷ 12"),
    YEAR_CALENDAR_DAYS(Period.JAHR, "Jahresstunden ÷ Tage des Jahres × Kalendertage des Monats"),
    YEAR_WEEKDAYS(Period.JAHR, "Jahresstunden ÷ Werktage Mo–Fr des Jahres × Werktage Mo–Fr des Monats"),
    YEAR_FOUR_WEEKS(Period.JAHR, "Jahresstunden ÷ 52 × 4");

    /** As the contract is written: "38,50 Std./Woche" or "104,00 Std./Jahr". */
    public enum Period {
        WOCHE, JAHR
    }

    public final Period period;
    public final String label;

    SollFormula(Period period, String label) {
        this.period = period;
        this.label = label;
    }

    /** The Soll of this month for these contract hours (per week or per year, as the formula's period). */
    public BigDecimal soll(BigDecimal hours, YearMonth month) {
        BigDecimal h = hours;
        BigDecimal result = switch (this) {
            case WEEKDAYS -> h.multiply(BigDecimal.valueOf(weekdays(month))).divide(BigDecimal.valueOf(5), 10, RoundingMode.HALF_UP);
            case MON_TO_SAT -> h.multiply(BigDecimal.valueOf(monToSat(month))).divide(BigDecimal.valueOf(6), 10, RoundingMode.HALF_UP);
            case CALENDAR_DAYS -> h.multiply(BigDecimal.valueOf(month.lengthOfMonth())).divide(BigDecimal.valueOf(7), 10, RoundingMode.HALF_UP);
            case AVERAGE_WEEKS -> h.multiply(BigDecimal.valueOf(13)).divide(BigDecimal.valueOf(3), 10, RoundingMode.HALF_UP);
            case FOUR_WEEKS -> h.multiply(BigDecimal.valueOf(4));
            case YEAR_TWELFTH -> h.divide(BigDecimal.valueOf(12), 10, RoundingMode.HALF_UP);
            case YEAR_CALENDAR_DAYS -> h.multiply(BigDecimal.valueOf(month.lengthOfMonth()))
                    .divide(BigDecimal.valueOf(Year.of(month.getYear()).length()), 10, RoundingMode.HALF_UP);
            case YEAR_WEEKDAYS -> h.multiply(BigDecimal.valueOf(weekdays(month)))
                    .divide(BigDecimal.valueOf(weekdaysOfYear(month.getYear())), 10, RoundingMode.HALF_UP);
            case YEAR_FOUR_WEEKS -> h.multiply(BigDecimal.valueOf(4)).divide(BigDecimal.valueOf(52), 10, RoundingMode.HALF_UP);
        };
        return result.setScale(2, RoundingMode.HALF_UP);
    }

    static int weekdays(YearMonth month) {
        return count(month, false);
    }

    static int monToSat(YearMonth month) {
        return count(month, true);
    }

    private static int count(YearMonth month, boolean withSaturday) {
        int n = 0;
        for (LocalDate d = month.atDay(1); !d.isAfter(month.atEndOfMonth()); d = d.plusDays(1)) {
            DayOfWeek w = d.getDayOfWeek();
            if (w != DayOfWeek.SUNDAY && (withSaturday || w != DayOfWeek.SATURDAY)) {
                n++;
            }
        }
        return n;
    }

    private static int weekdaysOfYear(int year) {
        int n = 0;
        for (int m = 1; m <= 12; m++) {
            n += weekdays(YearMonth.of(year, m));
        }
        return n;
    }
}
