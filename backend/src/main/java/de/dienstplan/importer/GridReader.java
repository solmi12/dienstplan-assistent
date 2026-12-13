package de.dienstplan.importer;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.dienstplan.importer.ImportedMonth.Contract;
import de.dienstplan.importer.ImportedMonth.Day;
import de.dienstplan.importer.ImportedMonth.Person;
import de.dienstplan.importer.ImportedMonth.Problem;

/**
 * Reads people, days, contract and balances from a sheet whose {@link Layout} is known. Pure: no database, no
 * Excel library. Never throws for content problems: they are in {@link ImportedMonth#problems()}.
 * <ul>
 *   <li>A person starts at a name in the name column with a Soll number or at least one code; a name without
 *       letters means another layout (error). The block goes on with the next row, then with rows whose name
 *       cell is empty or holds a contract ("… Std./Woche").</li>
 *   <li>A day cell "F6 AB" = code F6 and mark AB; the block's other rows add marks.</li>
 *   <li>Saldo = Saldo VM + Ist − Soll is checked (warning only). Numbers: 169.4, 169,40, 1.234,50.</li>
 *   <li>A day cell without text but with a fill colour keeps the colour (step D: the PDL is asked what it means),
 *       unless the colour is decoration: the same as the person's name cell (striped rows), as the day's header
 *       cell (weekends) or as the cell of more than half of the people that day.</li>
 * </ul>
 */
final class GridReader {

    private static final Pattern CONTRACT = Pattern.compile(
            "(?i)^\\s*(\\d{1,4}(?:[.,]\\d{1,2})?)\\s*Std\\.?\\s*/\\s*(Woche|Jahr)\\s*$");
    private static final Pattern CONTRACT_HINT = Pattern.compile("(?i)Std\\.?\\s*/");
    private static final List<String> WEEKDAYS = List.of("mo", "di", "mi", "do", "fr", "sa", "so");
    private static final String HOLIDAY = "fe";
    private static final BigDecimal SALDO_TOLERANCE = new BigDecimal("0.01");
    private static final Pattern DAY_NUMBER = Pattern.compile("(\\d{1,2})\\.?");
    private static final String LAYOUT_NOT_RECOGNISED = "Aufbau der Datei nicht erkannt: In Zelle %s steht „%s“ statt eines Namens. "
            + "Bitte zeigen, in welcher Spalte die Namen stehen und wie viele Zeilen jede Person hat.";

    static final String ROWS_PER_PERSON_MISSING = "In Zelle %s steht „%s“ unter „%s“: das sieht nach einer weiteren Person "
            + "aus. Bitte angeben, wie viele Zeilen jede Person hat (oder wo der Titel steht).";

    private final SheetGrid grid;
    private final Layout layout;
    private final List<Problem> problems = new ArrayList<>();

    GridReader(SheetGrid grid, Layout layout) {
        this.grid = grid;
        this.layout = layout;
    }

    ImportedMonth read() {
        YearMonth month = layout.month();
        Map<Integer, Integer> dayColumns = dayColumns(month);
        if (layout.soll() == null) {
            problems.add(new Problem(Problem.Level.WARNING, null, "Spalte \"Soll\" nicht gefunden: Soll und Saldo VM fehlen"));
        }
        List<LocalDate> holidays = layout.weekdayRow() == null ? List.of() : checkWeekdays(layout.weekdayRow(), dayColumns, month);
        if (hasError()) {
            return new ImportedMonth(month, holidays, List.of(), problems);
        }
        List<Person> people = withoutColumnColours(readPeople(dayColumns, month));
        if (people.isEmpty() && !hasError()) {
            problems.add(new Problem(Problem.Level.ERROR, null, "Keine Mitarbeiter gefunden"));
        }
        return new ImportedMonth(month, holidays, people, problems);
    }

    private boolean hasError() {
        return problems.stream().anyMatch(p -> p.level() == Problem.Level.ERROR);
    }

    // ---- header ----

    /**
     * Day of month by column, for 1..length of the month, from the first day column on. A day is written "1",
     * "1." or as a date of the month (a date of another month is not a day of this plan).
     */
    private Map<Integer, Integer> dayColumns(YearMonth month) {
        Map<Integer, Integer> result = new LinkedHashMap<>();
        int r = layout.dayHeaderRow();
        for (int c = layout.firstDayColumn(); c < grid.width(r); c++) {
            Integer day = dayNumber(grid.cell(r, c), month);
            if (day != null && day >= 1 && day <= month.lengthOfMonth() && !result.containsValue(day)) {
                result.put(c, day);
            }
        }
        if (result.size() != month.lengthOfMonth()) {
            problems.add(new Problem(Problem.Level.ERROR, null, "Nur %d von %d Tagen in der Kopfzeile gefunden"
                    .formatted(result.size(), month.lengthOfMonth())));
        }
        return result;
    }

    private static Integer dayNumber(SheetGrid.GridCell cell, YearMonth month) {
        if (cell.date() != null) {
            return YearMonth.from(cell.date()).equals(month) ? cell.date().getDayOfMonth() : null;
        }
        Matcher m = DAY_NUMBER.matcher(cell.text());
        return m.matches() ? Integer.parseInt(m.group(1)) : null;
    }

    /** The weekday row must fit the month (else the month was read wrong). "Fe" = holiday. */
    private List<LocalDate> checkWeekdays(int weekdayRow, Map<Integer, Integer> dayColumns, YearMonth month) {
        List<LocalDate> holidays = new ArrayList<>();
        dayColumns.forEach((column, day) -> {
            LocalDate date = month.atDay(day);
            String shown = grid.text(weekdayRow, column);
            String t = shown.toLowerCase(Locale.GERMAN);
            if (t.isEmpty()) {
                return;
            }
            if (t.startsWith(HOLIDAY)) {
                holidays.add(date);
            } else if (!t.startsWith(WEEKDAYS.get(date.getDayOfWeek().getValue() - 1))) {
                problems.add(new Problem(Problem.Level.ERROR, SheetGrid.ref(weekdayRow, column),
                        "Wochentag \"%s\" passt nicht zum %d.%d.%d (%s)".formatted(shown,
                                day, month.getMonthValue(), month.getYear(), weekdayName(date.getDayOfWeek()))));
            }
        });
        return holidays;
    }

    // ---- people ----

    private List<Person> readPeople(Map<Integer, Integer> dayColumns, YearMonth month) {
        List<Person> people = new ArrayList<>();
        int nameColumn = layout.nameColumn();
        int r = layout.firstPersonRow();
        int last = lastRow();
        while (r <= last) {
            String name = nameAt(r);
            if (name.isEmpty()) {
                r++;
                continue;
            }
            if (!isPersonStart(r, dayColumns)) {
                if (layout.lastPersonRow() != null) {
                    r++; // the PDL said where the people end: a line in between (e.g. "Nachtdienst") is skipped
                    continue;
                }
                if (!personBelow(r, dayColumns)) {
                    break; // e.g. "Unterschrift der Pflegedienstleitung:"
                }
                // a heading between groups ("Wohnbereich B") or a person without any entry: never silently
                problems.add(new Problem(Problem.Level.WARNING, SheetGrid.ref(r, nameColumn),
                        "Zeile %d „%s“ übersprungen: keine Dienste eingetragen".formatted(r + 1, name)));
                r++;
                continue;
            }
            if (!name.matches(".*\\p{L}.*")) {
                // e.g. a running number "1": another layout (one row per person, Nr | Name | ...)
                String ref = SheetGrid.ref(r, nameColumn);
                problems.add(new Problem(Problem.Level.ERROR, ref, LAYOUT_NOT_RECOGNISED.formatted(ref, name)));
                return List.of();
            }
            String below = nextPersonBelow(r);
            if (below != null) {
                // automatic blocks would take that person as row 2 of this one: ask instead of merging them
                String ref = SheetGrid.ref(r + 1, nameColumn);
                problems.add(new Problem(Problem.Level.ERROR, ref, ROWS_PER_PERSON_MISSING.formatted(ref, below, name)));
                return List.of();
            }
            int end = blockEnd(r);
            people.add(person(r, end, name, dayColumns, month));
            r = end + 1;
        }
        return people;
    }

    /**
     * The name in row r: the name cell, or with first and last name in two columns "Nachname, Vorname" (as the standard layout
     * writes it, so people are matched the same way); only one of them filled = that one.
     */
    private String nameAt(int r) {
        String last = grid.text(r, layout.nameColumn());
        if (layout.firstNameColumn() == null) {
            return last;
        }
        String first = grid.text(r, layout.firstNameColumn());
        return last.isEmpty() || first.isEmpty() ? last + first : last + ", " + first;
    }

    /** Does a person (a name with letters and a Soll or a code) start somewhere below this row? */
    private boolean personBelow(int r, Map<Integer, Integer> dayColumns) {
        for (int below = r + 1; below <= lastRow(); below++) {
            if (nameAt(below).matches(".*\\p{L}.*") && isPersonStart(below, dayColumns)) {
                return true;
            }
        }
        return false;
    }

    /** A person starts with a name and a Soll number or at least one code. */
    private boolean isPersonStart(int r, Map<Integer, Integer> dayColumns) {
        if (layout.soll() != null && !grid.text(r, layout.soll().column()).isEmpty()) {
            return true;
        }
        return dayColumns.keySet().stream().anyMatch(c -> !grid.text(r, c).isEmpty());
    }

    /**
     * Automatic blocks (no rows per person) always take the row below the name. In the standard layout the title stands there;
     * if the layout says nothing about a title there and the cell holds a name-like text (not a contract), it is
     * most likely the next person of a one-row-per-person file: that text, else null.
     */
    private String nextPersonBelow(int r) {
        if (layout.rowsPerPerson() != null || r + 1 > lastRow()) {
            return null;
        }
        Layout.Field title = layout.title();
        boolean titleBelow = title != null && title.column() == layout.nameColumn()
                && Integer.valueOf(1).equals(title.rowOffset());
        String below = nameAt(r + 1);
        if (titleBelow || !below.matches(".*\\p{L}.*") || CONTRACT_HINT.matcher(below).find()) {
            return null;
        }
        return below;
    }

    /** The last row that may belong to a person. */
    private int lastRow() {
        return layout.lastPersonRow() == null ? grid.lastRow() : Math.min(layout.lastPersonRow(), grid.lastRow());
    }

    /**
     * Fixed rows per person: exactly those. Else (standard layout) row 2 always belongs to the block. After it: contract
     * rows and rows with an empty name cell (more marks). The next name, the signature line or an empty row ends it.
     */
    private int blockEnd(int start) {
        if (layout.rowsPerPerson() != null) {
            return Math.max(start, Math.min(start + layout.rowsPerPerson() - 1, lastRow()));
        }
        int end = Math.min(start + 1, lastRow());
        for (int r = start + 2; r <= lastRow(); r++) {
            String name = nameAt(r);
            boolean contractRow = CONTRACT_HINT.matcher(name).find();
            boolean moreMarks = name.isEmpty() && grid.hasAnyValue(r);
            if (!contractRow && !moreMarks) {
                break;
            }
            end = r;
        }
        return end;
    }

    private Person person(int start, int end, String name, Map<Integer, Integer> dayColumns, YearMonth month) {
        String title = textAt(layout.title(), start, end);
        String contractText = contractText(start, end);
        Contract contract = contract(contractText, start, name);

        BigDecimal soll = numberAt(layout.soll(), start, end, "Soll");
        BigDecimal saldoVm = numberAt(layout.saldoVm(), start, end, "Saldo VM");
        BigDecimal ist = numberAt(layout.ist(), start, end, "Ist");
        BigDecimal saldo = numberAt(layout.saldo(), start, end, "Saldo");
        checkSaldo(start, name, soll, saldoVm, ist, saldo);

        List<Day> days = new ArrayList<>();
        dayColumns.forEach((column, day) -> {
            List<String> tokens = new ArrayList<>(Arrays.asList(grid.text(start, column).split("\\s+")));
            tokens.removeIf(String::isEmpty);
            String code = tokens.isEmpty() ? null : tokens.removeFirst();
            String colour = code == null ? colour(start, column) : null;
            List<String> marks = new ArrayList<>(tokens);
            for (int r = start + 1; r <= end; r++) {
                for (String mark : grid.text(r, column).split("\\s+")) {
                    if (!mark.isEmpty()) {
                        marks.add(mark);
                    }
                }
            }
            days.add(new Day(month.atDay(day), code, marks, SheetGrid.ref(start, column), colour));
        });
        return new Person(name, title, contractText, contract, soll, saldoVm, ist, saldo, days, start + 1);
    }

    /** The fill of an empty code cell, unless it is the colour of the name cell or the day's header cells. */
    private String colour(int row, int column) {
        String fill = grid.cell(row, column).fill();
        if (fill == null || fill.equals(grid.cell(row, layout.nameColumn()).fill())
                || fill.equals(grid.cell(layout.dayHeaderRow(), column).fill())
                || layout.weekdayRow() != null && fill.equals(grid.cell(layout.weekdayRow(), column).fill())) {
            return null;
        }
        return fill;
    }

    /**
     * A colour that more than half of the people have on a day colours the column (e.g. weekends): no meaning.
     * Needs at least 3 people (with 1 or 2 every colour would be "the column's").
     */
    private static List<Person> withoutColumnColours(List<Person> people) {
        Map<LocalDate, Map<String, Integer>> counts = new java.util.HashMap<>();
        for (Person p : people) {
            for (Day d : p.days()) {
                if (d.colour() != null) {
                    counts.computeIfAbsent(d.date(), x -> new java.util.HashMap<>()).merge(d.colour(), 1, Integer::sum);
                }
            }
        }
        if (counts.isEmpty() || people.size() < 3) {
            return people;
        }
        return people.stream().map(p -> new Person(p.name(), p.title(), p.contractText(), p.contract(), p.soll(),
                p.saldoVm(), p.ist(), p.saldo(), p.days().stream().map(d -> d.colour() != null
                        && counts.get(d.date()).get(d.colour()) * 2 > people.size()
                        ? new Day(d.date(), d.code(), d.marks(), d.cell()) : d).toList(), p.row())).toList();
    }

    /** The field's text, or null if the layout has no such field, the block is too short or the cell is empty. */
    private String textAt(Layout.Field field, int start, int end) {
        if (field == null || start + field.rowOffset() > end) {
            return null;
        }
        String text = grid.text(start + field.rowOffset(), field.column());
        return text.isEmpty() ? null : text;
    }

    /**
     * The contract text: at its row, or (row not fixed) the last row of the block that looks like one
     * (standard layout blocks: from the third row on).
     */
    private String contractText(int start, int end) {
        Layout.Field field = layout.contract();
        if (field == null) {
            return null;
        }
        if (field.rowOffset() != null) {
            return textAt(field, start, end);
        }
        String found = null;
        for (int r = layout.rowsPerPerson() == null ? start + 2 : start; r <= end; r++) {
            if (CONTRACT_HINT.matcher(grid.text(r, field.column())).find()) {
                found = grid.text(r, field.column());
            }
        }
        return found;
    }

    private Contract contract(String text, int start, String name) {
        String ref = SheetGrid.ref(start, layout.nameColumn());
        if (text == null) {
            problems.add(new Problem(Problem.Level.WARNING, ref,
                    "%s: Vertragsstunden fehlen (z. B. \"38,50 Std./Woche\")".formatted(name)));
            return null;
        }
        Matcher m = CONTRACT.matcher(text);
        if (!m.matches()) {
            problems.add(new Problem(Problem.Level.WARNING, ref, "%s: Vertrag \"%s\" nicht verstanden".formatted(name, text)));
            return null;
        }
        return new Contract(parse(m.group(1)), "woche".equalsIgnoreCase(m.group(2))
                ? Contract.Period.WOCHE : Contract.Period.JAHR);
    }

    /** "38,50 Std./Woche" as {@link Contract}, or null if the text is not such a contract (other readers). */
    static Contract contractOf(String text) {
        Matcher m = text == null ? null : CONTRACT.matcher(text.strip());
        if (m == null || !m.matches()) {
            return null;
        }
        return new Contract(parse(m.group(1)), "woche".equalsIgnoreCase(m.group(2))
                ? Contract.Period.WOCHE : Contract.Period.JAHR);
    }

    /** Saldo = Saldo VM + Ist - Soll, as on the printed plan. A mismatch is only a warning. */
    private void checkSaldo(int start, String name, BigDecimal soll, BigDecimal saldoVm, BigDecimal ist, BigDecimal saldo) {
        if (soll == null || saldoVm == null || ist == null || saldo == null) {
            return;
        }
        BigDecimal expected = saldoVm.add(ist).subtract(soll);
        if (expected.subtract(saldo).abs().compareTo(SALDO_TOLERANCE) > 0) {
            problems.add(new Problem(Problem.Level.WARNING, SheetGrid.ref(start + layout.saldo().rowOffset(), layout.saldo().column()),
                    "%s: Saldo %s passt nicht zu Saldo VM + Ist − Soll = %s".formatted(name, german(saldo), german(expected))));
        }
    }

    // ---- cells ----

    private BigDecimal numberAt(Layout.Field field, int start, int end, String what) {
        if (field == null || start + field.rowOffset() > end) {
            return null;
        }
        int r = start + field.rowOffset();
        int c = field.column();
        SheetGrid.GridCell cell = grid.cell(r, c);
        if (cell.text().isEmpty()) {
            return null;
        }
        if (cell.number() != null) {
            return BigDecimal.valueOf(cell.number()).stripTrailingZeros();
        }
        try {
            return parse(cell.text());
        } catch (NumberFormatException e) {
            problems.add(new Problem(Problem.Level.WARNING, SheetGrid.ref(r, c), "%s \"%s\" ist keine Zahl".formatted(what, cell.text())));
            return null;
        }
    }

    /** "169.4", "169,40", "-3,75", "1.234,50". */
    static BigDecimal parse(String text) {
        String t = text.strip().replace(" ", "");
        if (t.contains(",")) {
            t = t.replace(".", "").replace(',', '.');
        }
        return new BigDecimal(t).stripTrailingZeros();
    }

    private static String german(BigDecimal value) {
        return value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    private static String weekdayName(DayOfWeek day) {
        return WEEKDAYS.get(day.getValue() - 1).substring(0, 1).toUpperCase() + WEEKDAYS.get(day.getValue() - 1).substring(1);
    }
}
