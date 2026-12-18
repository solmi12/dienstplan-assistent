package de.dienstplan.importer;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import de.dienstplan.importer.GridAgent.Day;
import de.dienstplan.importer.GridAgent.Recheck;
import de.dienstplan.importer.GridAgent.Row;
import de.dienstplan.importer.PeopleAgent.Person;
import de.dienstplan.importer.PlanPictureReader.LegendCode;

/**
 * Checker D of the AI import (decision 2026-12-17 part 2 D, user answers 2026-12-17 and 2026-12-18). Pure code, no
 * AI, no database. Checks what the agents read against each other:
 * <ul>
 * <li>every grid row matches exactly one person of the PeopleAgent (exact name), names are unique;</li>
 * <li>the header has as many day columns as the month has days; every day of a row lies in the month, once;</li>
 * <li>every code and mark is explained by the document's legend or is a code of the home, else the PDL is asked;</li>
 * <li>hours: sum of the hours of the day codes and marks (no hours = 0, Urlaub = 0) must equal the printed Ist
 * exactly; Urlaub days are counted separately;</li>
 * <li>formula: Saldo = Saldo VM + Ist - Soll, when all four are printed. Ist is never compared with Soll.</li>
 * </ul>
 * A failed check makes the row "check me" with a German reason for the PDL. Problems the grid agent could fix by
 * reading again also get an English hint for agent E ({@link #rechecks}); the hint never names a value to write.
 */
final class PlanChecker {

    /** A code the home already has: its hours (null = none) and whether it is Urlaub (counted as days, 0 h). */
    record HomeCode(BigDecimal hours, boolean holiday) {
    }

    /**
     * One reason a row must be checked.
     *
     * @param text German, shown to the PDL
     * @param hint English, for agent E; null when reading the grid again cannot help
     */
    record Issue(String text, String hint) {
    }

    /**
     * The result for one grid row.
     *
     * @param person      the matching person of the PeopleAgent, or null
     * @param codeHours   sum of the hours of the codes and marks; null when it could not be summed
     * @param holidayDays Urlaub days of the row
     */
    record RowCheck(int row, String rowName, Person person, BigDecimal codeHours, int holidayDays, List<Issue> issues) {

        boolean checkMe() {
            return !issues.isEmpty();
        }
    }

    /**
     * @param unknownCodes codes and marks neither the legend nor the home explains, as first written: ask the PDL
     * @param problems     German notes about the whole plan (header, people without a grid row)
     */
    record Result(List<RowCheck> rows, Set<String> unknownCodes, List<String> problems) {

        /** The rows agent E should read again, each with its hints joined. */
        List<Recheck> rechecks() {
            List<Recheck> out = new ArrayList<>();
            for (RowCheck r : rows) {
                List<String> hints = r.issues().stream().map(Issue::hint).filter(h -> h != null).toList();
                if (!hints.isEmpty()) {
                    out.add(new Recheck(r.rowName(), String.join("; ", hints)));
                }
            }
            return out;
        }
    }

    private PlanChecker() {
    }

    /**
     * @param month     the plan's month, or null when not known yet (then no day checks)
     * @param grid      agent C's reading
     * @param people    agent B's reading
     * @param legend    agent A's codes (may be empty)
     * @param homeCodes the home's codes by code (any case)
     */
    static Result check(YearMonth month, GridAgent.Reading grid, PeopleAgent.Reading people, List<LegendCode> legend,
                        Map<String, HomeCode> homeCodes) {
        List<String> problems = new ArrayList<>();
        if (month != null && grid.daysInHeader() != null && grid.daysInHeader() != month.lengthOfMonth()) {
            problems.add("Der Plan zeigt %d Tagesspalten, %s hat aber %d Tage".formatted(grid.daysInHeader(),
                    month, month.lengthOfMonth()));
        }
        Map<String, Explained> codes = explained(legend, homeCodes);

        Map<String, List<Person>> byName = new HashMap<>();
        people.people().forEach(p -> byName.computeIfAbsent(name(p.name()), k -> new ArrayList<>()).add(p));
        Map<String, Integer> rowsPerName = new HashMap<>();
        grid.rows().forEach(r -> rowsPerName.merge(name(r.rowName()), 1, Integer::sum));

        Map<String, String> unknown = new LinkedHashMap<>();
        List<RowCheck> rows = new ArrayList<>();
        Set<String> matched = new HashSet<>();
        for (Row row : grid.rows()) {
            List<Issue> issues = new ArrayList<>();
            String key = name(row.rowName());
            List<Person> found = byName.getOrDefault(key, List.of());
            Person person = null;
            if (rowsPerName.get(key) > 1) {
                issues.add(new Issue("Name „%s“ steht mehrmals im Dienstplan".formatted(row.rowName()),
                        "the name '%s' appears in more than one row".formatted(row.rowName())));
            } else if (found.size() > 1) {
                issues.add(new Issue("Name „%s“ steht mehrmals in der Personenliste".formatted(row.rowName()), null));
            } else if (found.isEmpty()) {
                issues.add(new Issue("Name „%s“ passt zu keiner gelesenen Person".formatted(row.rowName()),
                        "the row name does not match a person name of the plan; read the name exactly as written"));
            } else {
                person = found.getFirst();
                matched.add(key);
            }

            days(month, row, issues);
            Sum sum = sum(row, codes, unknown, issues);
            if (person != null) {
                hours(person, sum, issues);
                formula(person, issues);
            }
            rows.add(new RowCheck(row.row(), row.rowName(), person, sum.complete ? sum.hours : null, sum.holidayDays,
                    List.copyOf(issues)));
        }
        for (Person p : people.people()) {
            if (!matched.contains(name(p.name())) && !rowsPerName.containsKey(name(p.name()))) {
                problems.add("Für „%s“ wurde keine Zeile im Dienstplan gelesen".formatted(p.name()));
            }
        }
        return new Result(List.copyOf(rows), Set.copyOf(new LinkedHashSet<>(unknown.values())), List.copyOf(problems));
    }

    // ---- days ----

    private static void days(YearMonth month, Row row, List<Issue> issues) {
        Set<Integer> seen = new HashSet<>();
        for (Day d : row.days()) {
            if (month != null && (d.day() < 1 || d.day() > month.lengthOfMonth())) {
                issues.add(new Issue("Tag %d gibt es im %s nicht".formatted(d.day(), month),
                        "day %d does not exist in this month".formatted(d.day())));
            } else if (!seen.add(d.day())) {
                issues.add(new Issue("Tag %d zweimal gelesen".formatted(d.day()),
                        "day %d was read twice".formatted(d.day())));
            }
            if (d.unclear()) {
                issues.add(new Issue("Tag %d nicht sicher lesbar%s".formatted(d.day(),
                        d.seen() == null ? "" : " (zu sehen: „%s“)".formatted(d.seen())),
                        "day %d could not be read for sure".formatted(d.day())));
            }
        }
    }

    // ---- codes and hours ----

    /** What a code means for the check: its hours (0 when none) and whether it is Urlaub. */
    private record Explained(BigDecimal hours, boolean holiday, boolean hoursUnreadable) {
    }

    /**
     * The document's legend first (the printed Ist was made from it), then the home's codes. Technical choice
     * 2026-12-18.
     */
    private static Map<String, Explained> explained(List<LegendCode> legend, Map<String, HomeCode> homeCodes) {
        Map<String, Explained> out = new HashMap<>();
        homeCodes.forEach((code, c) -> out.put(key(code), new Explained(
                c.holiday() || c.hours() == null ? BigDecimal.ZERO : c.hours(), c.holiday(), false)));
        for (LegendCode c : legend == null ? List.<LegendCode>of() : legend) {
            if (c == null || c.code() == null || c.code().isBlank()) {
                continue;
            }
            boolean holiday = "HOLIDAY".equalsIgnoreCase(c.kind() == null ? "" : c.kind().strip());
            String h = LegendCodeCheck.hours(c.hours());
            boolean unreadable = !holiday && h == null && c.hours() != null && !c.hours().isBlank();
            BigDecimal hours = holiday || h == null ? BigDecimal.ZERO : new BigDecimal(h);
            out.put(key(c.code()), new Explained(hours, holiday, unreadable));
        }
        return out;
    }

    private static final class Sum {
        BigDecimal hours = BigDecimal.ZERO;
        int holidayDays;
        boolean complete = true;
    }

    private static Sum sum(Row row, Map<String, Explained> codes, Map<String, String> unknown, List<Issue> issues) {
        Sum sum = new Sum();
        Set<String> reported = new HashSet<>();
        for (Day d : row.days()) {
            if (d.unclear()) {
                sum.complete = false;
            }
            List<String> written = new ArrayList<>();
            if (d.code() != null) {
                written.add(d.code());
            }
            written.addAll(d.marks());
            boolean holiday = false;
            for (String w : written) {
                Explained e = codes.get(key(w));
                if (e == null) {
                    unknown.putIfAbsent(key(w), w.strip());
                    sum.complete = false;
                    if (reported.add(key(w))) {
                        issues.add(new Issue("„%s“ steht nicht in der Legende und ist kein Dienstcode des Hauses"
                                .formatted(w.strip()), null));
                    }
                    continue;
                }
                if (e.hoursUnreadable()) {
                    sum.complete = false;
                    if (reported.add(key(w))) {
                        issues.add(new Issue("Stunden von „%s“ in der Legende nicht lesbar".formatted(w.strip()), null));
                    }
                }
                holiday |= e.holiday();
                sum.hours = sum.hours.add(e.hours());
            }
            if (holiday) {
                sum.holidayDays++;
            }
        }
        return sum;
    }

    /** Code hours vs printed Ist, exactly (user 2026-12-17). Soll is never compared with Ist (user 2026-12-18). */
    private static void hours(Person p, Sum sum, List<Issue> issues) {
        if (!sum.complete || p.ist() == null) {
            return; // not summable (already a reason) or no Ist printed: nothing to compare
        }
        BigDecimal ist = number(p.ist());
        if (ist == null) {
            issues.add(new Issue("Ist „%s“ nicht als Zahl lesbar".formatted(p.ist()), null));
        } else if (ist.compareTo(sum.hours) != 0) {
            issues.add(new Issue("Ist %s gedruckt, die Dienstcodes ergeben %s".formatted(p.ist(), german(sum.hours)),
                    "Ist %s printed, the codes give %s; check every day of this row".formatted(p.ist(),
                            german(sum.hours))));
        }
    }

    /** Saldo = Saldo VM + Ist - Soll, only when all four are printed (user 2026-12-18). */
    private static void formula(Person p, List<Issue> issues) {
        if (p.soll() == null || p.saldoVm() == null || p.ist() == null || p.saldo() == null) {
            return;
        }
        BigDecimal soll = number(p.soll()), vm = number(p.saldoVm()), ist = number(p.ist()), saldo = number(p.saldo());
        if (soll == null || vm == null || ist == null || saldo == null) {
            issues.add(new Issue("Soll, Saldo VM, Ist oder Saldo nicht als Zahl lesbar", null));
            return;
        }
        BigDecimal expected = vm.add(ist).subtract(soll);
        if (expected.compareTo(saldo) != 0) {
            issues.add(new Issue("Saldo %s gedruckt, Saldo VM + Ist − Soll ergibt %s".formatted(p.saldo(),
                    german(expected)), null));
        }
    }

    /**
     * A number as printed: "176,00", "-3,75", "+2,5", "1.234,50", "120 h", "3,75-" (minus at the end). Never
     * rounded. Anything else -> null.
     */
    static BigDecimal number(String text) {
        if (text == null) {
            return null;
        }
        String t = text.strip().replaceAll("(?i)\\s*(h|std\\.?|stunden)$", "").replace(" ", "")
                .replace('\u2212', '-');
        boolean minusAtEnd = t.endsWith("-");
        if (minusAtEnd) {
            t = "-" + t.substring(0, t.length() - 1);
        }
        if (t.contains(",")) {
            t = t.replace(".", "").replace(',', '.');
        }
        if (!t.matches("[+-]?\\d+(\\.\\d+)?")) {
            return null;
        }
        return new BigDecimal(t.startsWith("+") ? t.substring(1) : t);
    }

    private static String german(BigDecimal hours) {
        return hours.setScale(Math.max(2, hours.scale())).toPlainString().replace('.', ',');
    }

    private static String key(String code) {
        return code.strip().toLowerCase(Locale.GERMAN);
    }

    /** Names are compared exactly, only outer spaces and repeated inner spaces are ignored. */
    private static String name(String name) {
        return name.strip().replaceAll("\\s+", " ");
    }
}
