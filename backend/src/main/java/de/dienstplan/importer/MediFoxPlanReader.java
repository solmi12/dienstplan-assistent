package de.dienstplan.importer;

import java.io.IOException;
import java.io.InputStream;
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

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.ss.util.CellReference;

import de.dienstplan.importer.ImportedMonth.Contract;
import de.dienstplan.importer.ImportedMonth.Day;
import de.dienstplan.importer.ImportedMonth.Person;
import de.dienstplan.importer.ImportedMonth.Problem;

/**
 * Reads a MediFox "Gesamtplanung" as Excel into an {@link ImportedMonth}. Pure: no database, no lookups.
 *
 * <p>ASSUMPTION (2026-11-26): the layout follows docs/test-dienstplan-2026-12.xlsx, a test file built like
 * the printed MediFox plan; a real export may differ. All layout knowledge is in this class:
 * <ul>
 *   <li>Sheet "Dienstplan" (else the first sheet). Month and year somewhere in the first rows,
 *       e.g. "Gesamtplanung Pflege Dezember 2026".</li>
 *   <li>A header row with the day numbers 1..n, a column whose header contains "Soll", and "Ist" and
 *       "Saldo" columns. The row below has the weekdays (Mo, Di, ...; "Fe" = holiday).</li>
 *   <li>Per person a block: row 1 = name in column A, Soll, the codes per day, Ist, Saldo; row 2 =
 *       title, Saldo VM, marks per day (station AB / NB, FW, ...); a row with "Std./Woche" or
 *       "Std./Jahr" in column A = contract. Further rows with an empty column A belong to the block.</li>
 *   <li>A code cell like "F6 AB" (code and mark in one cell) is split.</li>
 * </ul>
 * Numbers may be written 169.4, 169,40 or 1.234,50.
 */
public final class MediFoxPlanReader {

    private static final String SHEET = "Dienstplan";
    private static final List<String> MONTHS = List.of("januar", "februar", "märz", "april", "mai", "juni", "juli",
            "august", "september", "oktober", "november", "dezember");
    private static final Pattern MONTH_YEAR = Pattern.compile(
            "(?i)\\b(" + String.join("|", MONTHS) + ")\\s+(\\d{4})\\b");
    private static final Pattern CONTRACT = Pattern.compile(
            "(?i)^\\s*(\\d{1,4}(?:[.,]\\d{1,2})?)\\s*Std\\.?\\s*/\\s*(Woche|Jahr)\\s*$");
    private static final Pattern CONTRACT_HINT = Pattern.compile("(?i)Std\\.?\\s*/");
    private static final List<String> WEEKDAYS = List.of("mo", "di", "mi", "do", "fr", "sa", "so");
    private static final String HOLIDAY = "fe";
    private static final BigDecimal SALDO_TOLERANCE = new BigDecimal("0.01");

    /** The error when the file names no month; the PDL may then give it ({@link #read(InputStream, YearMonth)}). */
    public static final String MONTH_NOT_FOUND = "Monat und Jahr nicht gefunden (z. B. \"Dezember 2026\" in der Überschrift)";

    private static final String LAYOUT_NOT_RECOGNISED = "Aufbau der Datei nicht erkannt: In Zelle %s steht „%s“ statt eines Namens. "
            + "Erwartet: pro Person 3 Zeilen (Name / Titel / Vertrag), der Name in Spalte A.";

    private final DataFormatter formatter = new DataFormatter(Locale.GERMANY);

    /** Reads the file. Never throws for content problems: they are in {@link ImportedMonth#problems()}. */
    public ImportedMonth read(InputStream in) {
        return read(in, null);
    }

    /**
     * Same, but if the file names no month, {@code monthIfMissing} is used (the PDL's answer).
     * A month in the file always wins.
     */
    public ImportedMonth read(InputStream in, YearMonth monthIfMissing) {
        try (Workbook workbook = WorkbookFactory.create(in)) {
            Sheet sheet = workbook.getSheet(SHEET) != null ? workbook.getSheet(SHEET) : workbook.getSheetAt(0);
            return new SheetReader(sheet, monthIfMissing).read();
        } catch (IOException | RuntimeException notExcel) {
            return failed("Die Datei ist keine lesbare Excel-Datei (.xlsx)");
        }
    }

    private static ImportedMonth failed(String message) {
        return new ImportedMonth(null, List.of(), List.of(),
                List.of(new Problem(Problem.Level.ERROR, null, message)));
    }

    /** State for reading one sheet. */
    private final class SheetReader {

        private final Sheet sheet;
        private final YearMonth monthIfMissing;
        private final List<Problem> problems = new ArrayList<>();

        SheetReader(Sheet sheet, YearMonth monthIfMissing) {
            this.sheet = sheet;
            this.monthIfMissing = monthIfMissing;
        }

        ImportedMonth read() {
            YearMonth month = findMonth();
            if (month == null) {
                month = monthIfMissing;
            }
            if (month == null) {
                return failed(MONTH_NOT_FOUND);
            }
            int headerRow = findHeaderRow();
            if (headerRow < 0) {
                return failed("Kopfzeile mit den Tagen 1, 2, 3, … nicht gefunden");
            }
            Map<Integer, Integer> dayColumns = dayColumns(headerRow, month);
            int sollColumn = columnContaining(headerRow, "soll");
            int istColumn = columnExactly(headerRow, "ist");
            int saldoColumn = columnExactly(headerRow, "saldo");
            if (sollColumn < 0) {
                problems.add(new Problem(Problem.Level.WARNING, null, "Spalte \"Soll\" nicht gefunden: Soll und Saldo VM fehlen"));
            }
            List<LocalDate> holidays = checkWeekdays(headerRow + 1, dayColumns, month);
            if (problems.stream().anyMatch(p -> p.level() == Problem.Level.ERROR)) {
                return new ImportedMonth(month, holidays, List.of(), problems);
            }
            List<Person> people = readPeople(headerRow + 2, dayColumns, month, sollColumn, istColumn, saldoColumn);
            if (people.isEmpty() && problems.stream().noneMatch(p -> p.level() == Problem.Level.ERROR)) {
                problems.add(new Problem(Problem.Level.ERROR, null, "Keine Mitarbeiter gefunden"));
            }
            return new ImportedMonth(month, holidays, people, problems);
        }

        // ---- header ----

        private YearMonth findMonth() {
            for (int r = 0; r <= Math.min(10, sheet.getLastRowNum()); r++) {
                for (Cell cell : rowOrEmpty(r)) {
                    Matcher m = MONTH_YEAR.matcher(text(cell));
                    if (m.find()) {
                        return YearMonth.of(Integer.parseInt(m.group(2)), MONTHS.indexOf(m.group(1).toLowerCase(Locale.GERMAN)) + 1);
                    }
                }
            }
            return null;
        }

        /** The first row that has the day numbers 1 and 2 next to each other. */
        private int findHeaderRow() {
            for (int r = 0; r <= Math.min(30, sheet.getLastRowNum()); r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                for (Cell cell : row) {
                    if ("1".equals(text(cell)) && "2".equals(text(row.getCell(cell.getColumnIndex() + 1)))) {
                        return r;
                    }
                }
            }
            return -1;
        }

        /** Day of month by column, for 1..length of the month. */
        private Map<Integer, Integer> dayColumns(int headerRow, YearMonth month) {
            Map<Integer, Integer> result = new LinkedHashMap<>();
            for (Cell cell : rowOrEmpty(headerRow)) {
                String t = text(cell);
                if (t.matches("\\d{1,2}")) {
                    int day = Integer.parseInt(t);
                    if (day >= 1 && day <= month.lengthOfMonth() && !result.containsValue(day)) {
                        result.put(cell.getColumnIndex(), day);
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
                String t = text(cell(weekdayRow, column)).toLowerCase(Locale.GERMAN);
                if (t.isEmpty()) {
                    return;
                }
                if (t.startsWith(HOLIDAY)) {
                    holidays.add(date);
                } else if (!t.startsWith(WEEKDAYS.get(date.getDayOfWeek().getValue() - 1))) {
                    problems.add(new Problem(Problem.Level.ERROR, ref(weekdayRow, column),
                            "Wochentag \"%s\" passt nicht zum %d.%d.%d (%s)".formatted(text(cell(weekdayRow, column)),
                                    day, month.getMonthValue(), month.getYear(), weekdayName(date.getDayOfWeek()))));
                }
            });
            return holidays;
        }

        // ---- people ----

        private List<Person> readPeople(int firstRow, Map<Integer, Integer> dayColumns, YearMonth month,
                                        int sollColumn, int istColumn, int saldoColumn) {
            List<Person> people = new ArrayList<>();
            int r = firstRow;
            int last = sheet.getLastRowNum();
            while (r <= last) {
                String name = text(cell(r, 0));
                if (name.isEmpty()) {
                    r++;
                    continue;
                }
                if (!isPersonStart(r, dayColumns, sollColumn)) {
                    break; // e.g. "Unterschrift der Pflegedienstleitung:"
                }
                if (!name.matches(".*\\p{L}.*")) {
                    // e.g. a running number "1" in column A: another layout (one row per person, Nr | Name | ...)
                    problems.add(new Problem(Problem.Level.ERROR, ref(r, 0), LAYOUT_NOT_RECOGNISED.formatted(ref(r, 0), name)));
                    return List.of();
                }
                int end = blockEnd(r);
                people.add(person(r, end, name, dayColumns, month, sollColumn, istColumn, saldoColumn));
                r = end + 1;
            }
            return people;
        }

        /** A person starts with a name and a Soll number or at least one code. */
        private boolean isPersonStart(int r, Map<Integer, Integer> dayColumns, int sollColumn) {
            if (sollColumn >= 0 && !text(cell(r, sollColumn)).isEmpty()) {
                return true;
            }
            return dayColumns.keySet().stream().anyMatch(c -> !text(cell(r, c)).isEmpty());
        }

        /**
         * Row 2 (title, Saldo VM) always belongs to the block. After it: the contract row and rows with an
         * empty column A (more marks). The next name, the signature line or an empty row ends the block.
         */
        private int blockEnd(int start) {
            int end = Math.min(start + 1, sheet.getLastRowNum());
            for (int r = start + 2; r <= sheet.getLastRowNum(); r++) {
                String a = text(cell(r, 0));
                boolean contractRow = CONTRACT_HINT.matcher(a).find();
                boolean moreMarks = a.isEmpty() && hasAnyValue(r);
                if (!contractRow && !moreMarks) {
                    break;
                }
                end = r;
            }
            return end;
        }

        private Person person(int start, int end, String name, Map<Integer, Integer> dayColumns, YearMonth month,
                              int sollColumn, int istColumn, int saldoColumn) {
            String title = start + 1 <= end ? emptyToNull(text(cell(start + 1, 0))) : null;
            String contractText = null;
            for (int r = start + 2; r <= end; r++) {
                if (CONTRACT_HINT.matcher(text(cell(r, 0))).find()) {
                    contractText = text(cell(r, 0));
                }
            }
            Contract contract = contract(contractText, start, name);

            BigDecimal soll = sollColumn < 0 ? null : number(start, sollColumn, "Soll");
            BigDecimal saldoVm = sollColumn < 0 || start + 1 > end ? null : number(start + 1, sollColumn, "Saldo VM");
            BigDecimal ist = istColumn < 0 ? null : number(start, istColumn, "Ist");
            BigDecimal saldo = saldoColumn < 0 ? null : number(start, saldoColumn, "Saldo");
            checkSaldo(start, saldoColumn, name, soll, saldoVm, ist, saldo);

            List<Day> days = new ArrayList<>();
            dayColumns.forEach((column, day) -> {
                List<String> tokens = new ArrayList<>(Arrays.asList(text(cell(start, column)).split("\\s+")));
                tokens.removeIf(String::isEmpty);
                String code = tokens.isEmpty() ? null : tokens.removeFirst();
                List<String> marks = new ArrayList<>(tokens);
                for (int r = start + 1; r <= end; r++) {
                    for (String mark : text(cell(r, column)).split("\\s+")) {
                        if (!mark.isEmpty()) {
                            marks.add(mark);
                        }
                    }
                }
                days.add(new Day(month.atDay(day), code, marks, ref(start, column)));
            });
            return new Person(name, title, contractText, contract, soll, saldoVm, ist, saldo, days, start + 1);
        }

        private Contract contract(String text, int start, String name) {
            if (text == null) {
                problems.add(new Problem(Problem.Level.WARNING, ref(start, 0),
                        "%s: Vertragsstunden fehlen (z. B. \"38,50 Std./Woche\")".formatted(name)));
                return null;
            }
            Matcher m = CONTRACT.matcher(text);
            if (!m.matches()) {
                problems.add(new Problem(Problem.Level.WARNING, ref(start, 0),
                        "%s: Vertrag \"%s\" nicht verstanden".formatted(name, text)));
                return null;
            }
            return new Contract(parse(m.group(1)), "woche".equalsIgnoreCase(m.group(2))
                    ? Contract.Period.WOCHE : Contract.Period.JAHR);
        }

        /** Saldo = Saldo VM + Ist - Soll, as on the printed plan. A mismatch is only a warning. */
        private void checkSaldo(int start, int saldoColumn, String name, BigDecimal soll, BigDecimal saldoVm,
                                BigDecimal ist, BigDecimal saldo) {
            if (soll == null || saldoVm == null || ist == null || saldo == null) {
                return;
            }
            BigDecimal expected = saldoVm.add(ist).subtract(soll);
            if (expected.subtract(saldo).abs().compareTo(SALDO_TOLERANCE) > 0) {
                problems.add(new Problem(Problem.Level.WARNING, ref(start, saldoColumn),
                        "%s: Saldo %s passt nicht zu Saldo VM + Ist − Soll = %s".formatted(name,
                                german(saldo), german(expected))));
            }
        }

        // ---- cells ----

        private BigDecimal number(int r, int c, String what) {
            Cell cell = cell(r, c);
            if (cell == null || text(cell).isEmpty()) {
                return null;
            }
            if (cell.getCellType() == CellType.NUMERIC
                    || cell.getCellType() == CellType.FORMULA && cell.getCachedFormulaResultType() == CellType.NUMERIC) {
                return BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros();
            }
            try {
                return parse(text(cell));
            } catch (NumberFormatException e) {
                problems.add(new Problem(Problem.Level.WARNING, ref(r, c),
                        "%s \"%s\" ist keine Zahl".formatted(what, text(cell))));
                return null;
            }
        }

        private int columnContaining(int r, String word) {
            for (Cell cell : rowOrEmpty(r)) {
                if (text(cell).toLowerCase(Locale.GERMAN).contains(word)) {
                    return cell.getColumnIndex();
                }
            }
            return -1;
        }

        private int columnExactly(int r, String word) {
            for (Cell cell : rowOrEmpty(r)) {
                if (text(cell).equalsIgnoreCase(word)) {
                    return cell.getColumnIndex();
                }
            }
            return -1;
        }

        private boolean hasAnyValue(int r) {
            for (Cell cell : rowOrEmpty(r)) {
                if (!text(cell).isEmpty()) {
                    return true;
                }
            }
            return false;
        }

        private Iterable<Cell> rowOrEmpty(int r) {
            Row row = sheet.getRow(r);
            return row != null ? row : List.of();
        }

        private Cell cell(int r, int c) {
            Row row = sheet.getRow(r);
            return row == null ? null : row.getCell(c);
        }

        private String text(Cell cell) {
            return cell == null ? "" : formatter.formatCellValue(cell).strip();
        }
    }

    // ---- helpers ----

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

    private static String emptyToNull(String text) {
        return text.isEmpty() ? null : text;
    }

    private static String ref(int r, int c) {
        return new CellReference(r, c).formatAsString(false);
    }

    private static String weekdayName(DayOfWeek day) {
        return WEEKDAYS.get(day.getValue() - 1).substring(0, 1).toUpperCase() + WEEKDAYS.get(day.getValue() - 1).substring(1);
    }
}
