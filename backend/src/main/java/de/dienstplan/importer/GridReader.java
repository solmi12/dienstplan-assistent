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
 * </ul>
 */
final class GridReader {

    private static final Pattern CONTRACT = Pattern.compile(
            "(?i)^\\s*(\\d{1,4}(?:[.,]\\d{1,2})?)\\s*Std\\.?\\s*/\\s*(Woche|Jahr)\\s*$");
    private static final Pattern CONTRACT_HINT = Pattern.compile("(?i)Std\\.?\\s*/");
    private static final List<String> WEEKDAYS = List.of("mo", "di", "mi", "do", "fr", "sa", "so");
    private static final String HOLIDAY = "fe";
    private static final BigDecimal SALDO_TOLERANCE = new BigDecimal("0.01");
    private static final String LAYOUT_NOT_RECOGNISED = "Aufbau der Datei nicht erkannt: In Zelle %s steht „%s“ statt eines Namens. "
            + "Erwartet: pro Person 3 Zeilen (Name / Titel / Vertrag), der Name in Spalte A.";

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
        List<Person> people = readPeople(dayColumns, month);
        if (people.isEmpty() && !hasError()) {
            problems.add(new Problem(Problem.Level.ERROR, null, "Keine Mitarbeiter gefunden"));
        }
        return new ImportedMonth(month, holidays, people, problems);
    }

    private boolean hasError() {
        return problems.stream().anyMatch(p -> p.level() == Problem.Level.ERROR);
    }

    // ---- header ----

    /** Day of month by column, for 1..length of the month, from the first day column on. */
    private Map<Integer, Integer> dayColumns(YearMonth month) {
        Map<Integer, Integer> result = new LinkedHashMap<>();
        int r = layout.dayHeaderRow();
        for (int c = layout.firstDayColumn(); c < grid.width(r); c++) {
            String t = grid.text(r, c);
            if (t.matches("\\d{1,2}")) {
                int day = Integer.parseInt(t);
                if (day >= 1 && day <= month.lengthOfMonth() && !result.containsValue(day)) {
                    result.put(c, day);
                }
            }
        }
        if (result.size() != month.lengthOfMonth()) {
            problems.add(new Problem(Problem.Level.ERROR, null, "Nur %d von %d Tagen in der Kopfzeile gefunden"
                    .formatted(result.size(), month.lengthOfMonth())));
        }
        return result;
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
        int last = grid.lastRow();
        while (r <= last) {
            String name = grid.text(r, nameColumn);
            if (name.isEmpty()) {
                r++;
                continue;
            }
            if (!isPersonStart(r, dayColumns)) {
                break; // e.g. "Unterschrift der Pflegedienstleitung:"
            }
            if (!name.matches(".*\\p{L}.*")) {
                // e.g. a running number "1": another layout (one row per person, Nr | Name | ...)
                String ref = SheetGrid.ref(r, nameColumn);
                problems.add(new Problem(Problem.Level.ERROR, ref, LAYOUT_NOT_RECOGNISED.formatted(ref, name)));
                return List.of();
            }
            int end = blockEnd(r);
            people.add(person(r, end, name, dayColumns, month));
            r = end + 1;
        }
        return people;
    }

    /** A person starts with a name and a Soll number or at least one code. */
    private boolean isPersonStart(int r, Map<Integer, Integer> dayColumns) {
        if (layout.soll() != null && !grid.text(r, layout.soll().column()).isEmpty()) {
            return true;
        }
        return dayColumns.keySet().stream().anyMatch(c -> !grid.text(r, c).isEmpty());
    }

    /**
     * Row 2 always belongs to the block. After it: contract rows and rows with an empty name cell (more marks).
     * The next name, the signature line or an empty row ends the block.
     */
    private int blockEnd(int start) {
        int end = Math.min(start + 1, grid.lastRow());
        for (int r = start + 2; r <= grid.lastRow(); r++) {
            String name = grid.text(r, layout.nameColumn());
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
            List<String> marks = new ArrayList<>(tokens);
            for (int r = start + 1; r <= end; r++) {
                for (String mark : grid.text(r, column).split("\\s+")) {
                    if (!mark.isEmpty()) {
                        marks.add(mark);
                    }
                }
            }
            days.add(new Day(month.atDay(day), code, marks, SheetGrid.ref(start, column)));
        });
        return new Person(name, title, contractText, contract, soll, saldoVm, ist, saldo, days, start + 1);
    }

    /** The field's text, or null if the layout has no such field, the block is too short or the cell is empty. */
    private String textAt(Layout.Field field, int start, int end) {
        if (field == null || start + field.rowOffset() > end) {
            return null;
        }
        String text = grid.text(start + field.rowOffset(), field.column());
        return text.isEmpty() ? null : text;
    }

    /** The contract text: at its row, or (row not fixed) the last row from the third on that looks like one. */
    private String contractText(int start, int end) {
        Layout.Field field = layout.contract();
        if (field == null) {
            return null;
        }
        if (field.rowOffset() != null) {
            return textAt(field, start, end);
        }
        String found = null;
        for (int r = start + 2; r <= end; r++) {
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
