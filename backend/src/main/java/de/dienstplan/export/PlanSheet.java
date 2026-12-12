package de.dienstplan.export;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import de.dienstplan.schedules.ScheduleDtos.Balance;
import de.dienstplan.schedules.ScheduleDtos.Entry;
import de.dienstplan.schedules.ScheduleDtos.MonthPlan;
import de.dienstplan.schedules.ScheduleDtos.PersonPlan;

/**
 * What an export shows, the same as the Dienstplan page: per person name, group, station, the codes of each day
 * and Soll / Saldo VM / Ist / Saldo; plus the legend of the codes used. Pure.
 *
 * @param title    "Dienstplan März 2027", with " – Vorschlag 2" for a suggestion
 * @param subtitle home name and when it was made
 */
record PlanSheet(String title, String subtitle, List<LocalDate> days, List<Row> rows, List<LegendLine> legend) {

    private static final String[] MONTHS = {"Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August",
            "September", "Oktober", "November", "Dezember"};
    private static final String[] WEEKDAYS = {"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"};
    private static final DateTimeFormatter MADE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    /**
     * @param cells     per day of the month the codes ("" = nothing; several entries joined with "/")
     * @param outside   per day: outside "Aktiv ab/bis" (greyed out)
     * @param soll      balance values, null = unknown
     */
    record Row(String name, String group, String station, List<String> cells, List<Boolean> outside, BigDecimal soll,
               BigDecimal saldoVm, BigDecimal ist, BigDecimal saldo) {
    }

    /** One code used in the plan: times "06:15–13:45" (split shifts "… / …"), hours as in the legend or "". */
    record LegendLine(String code, String label, String times, String hours) {
    }

    /** A station the export is limited to: code as in plan cells ("AB") and name ("Altbau"). */
    record Station(String code, String name) {
    }

    static PlanSheet of(MonthPlan plan, Integer variant, String homeName, LocalDateTime made) {
        return of(plan, variant, null, homeName, made);
    }

    /**
     * @param variant null = the month's plan; 1-3 = that suggestion: Ist = hours of its entries and Saldo = Saldo VM
     *                + Ist - Soll (the stored values belong to the plan, not to the suggestion)
     * @param station null = everybody; else only the people of that station: home station there, or at least one entry
     *                on it in the month (their whole row is shown, also days on other stations)
     */
    static PlanSheet of(MonthPlan plan, Integer variant, Station station, String homeName, LocalDateTime made) {
        YearMonth month = YearMonth.parse(plan.month());
        String title = "Dienstplan " + MONTHS[month.getMonthValue() - 1] + " " + month.getYear()
                + (station == null ? "" : " – Station " + station.name() + " (" + station.code() + ")")
                + (variant == null ? "" : " – Vorschlag " + variant);
        String subtitle = (homeName == null ? "" : homeName + " · ") + "erstellt am " + MADE.format(made);

        Map<String, LegendLine> legend = new TreeMap<>(Comparator.comparing((String c) -> c.toLowerCase(Locale.GERMAN))
                .thenComparing(Comparator.naturalOrder()));
        List<Row> rows = new ArrayList<>();
        for (PersonPlan p : plan.people()) {
            if (station != null && !belongsTo(p, station.code())) {
                continue;
            }
            Map<LocalDate, List<String>> byDay = new LinkedHashMap<>();
            BigDecimal hours = BigDecimal.ZERO;
            for (Entry e : p.entries()) {
                byDay.computeIfAbsent(e.date(), d -> new ArrayList<>()).add(e.code());
                legend.putIfAbsent(e.code(), new LegendLine(e.code(), nullToEmpty(e.label()), times(e), hours(e.hours())));
                if (e.hours() != null) {
                    hours = hours.add(new BigDecimal(e.hours()));
                }
            }
            List<String> cells = plan.days().stream().map(d -> String.join("/", byDay.getOrDefault(d, List.of()))).toList();
            List<Boolean> outside = plan.days().stream()
                    .map(d -> d.isBefore(p.activeFrom()) || (p.activeUntil() != null && d.isAfter(p.activeUntil()))).toList();
            Balance b = p.balance();
            BigDecimal soll = b == null ? null : b.soll();
            BigDecimal saldoVm = b == null ? null : b.saldoVm();
            BigDecimal ist = b == null ? null : b.ist();
            BigDecimal saldo = b == null ? null : b.saldo();
            if (variant != null) {
                ist = hours;
                saldo = soll == null || saldoVm == null ? null : saldoVm.add(ist).subtract(soll);
            }
            rows.add(new Row(p.name(), groupName(p.group()), nullToEmpty(p.homeStationCode()), cells, outside,
                    soll, saldoVm, ist, saldo));
        }
        return new PlanSheet(title, subtitle, plan.days(), rows, List.copyOf(legend.values()));
    }

    private static boolean belongsTo(PersonPlan p, String code) {
        return code.equalsIgnoreCase(p.homeStationCode())
                || p.entries().stream().anyMatch(e -> code.equalsIgnoreCase(e.stationCode()));
    }

    static String weekday(LocalDate day) {
        return WEEKDAYS[day.getDayOfWeek().getValue() - 1];
    }

    static boolean weekend(LocalDate day) {
        return day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY;
    }

    /** "38,50"; null = "". */
    static String number(BigDecimal value) {
        if (value == null) {
            return "";
        }
        DecimalFormat f = new DecimalFormat("0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY));
        return f.format(value.setScale(2, RoundingMode.HALF_UP));
    }

    static String groupName(String group) {
        if (group == null) {
            return "Gruppe fehlt";
        }
        return switch (group) {
            case "FACHKRAFT" -> "Fachkraft";
            case "HELFER" -> "Helfer";
            case "AZUBI" -> "Azubi";
            case "VERWALTUNG" -> "Verwaltung";
            case "SONSTIGE" -> "Sonstige";
            default -> group;
        };
    }

    private static String times(Entry e) {
        if (e.start() == null || e.end() == null) {
            return "";
        }
        String t = e.start() + "–" + e.end();
        return e.start2() == null || e.end2() == null ? t : t + " / " + e.start2() + "–" + e.end2();
    }

    /** Hours as in the legend ("7.00" -> "7,00"), never recalculated; none = "". */
    private static String hours(String hours) {
        return hours == null ? "" : number(new BigDecimal(hours));
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
