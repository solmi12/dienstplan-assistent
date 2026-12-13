package de.dienstplan.importer;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.apache.poi.ss.util.CellReference;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.dienstplan.web.FieldProblemsException;

/**
 * Where everything is in the plan sheet, as the PDL sees it in Excel: rows 1-based, columns as letters ("C").
 * Returned by the preview (what the app found) and sent back by the PDL (part "layout" of the preview and the
 * import) when the app did not understand the file or found it wrong (import of any layout, step B). The month
 * is not part of it: it comes from the file or the "month" parameter.
 *
 * @param sheet          name of the sheet; null = the one the app picks ("Dienstplan", else the first)
 * @param dayHeaderRow   row with the days 1, 2, 3, … (also "1." or a date)
 * @param firstDayColumn column of day 1
 * @param weekdayRow     row with Mo, Di, … (checks the month, "Fe" = holiday), or null
 * @param nameColumn     column with the names
 * @param firstPersonRow first row of the first person
 * @param lastPersonRow  last row that belongs to a person, or null = until a line that is no person
 * @param rowsPerPerson  1-10 rows per person, or null = automatic (standard layout: name, title, then contract rows)
 * @param title          where the title is, or null; the others the same
 * @param firstNameColumn column of the first name when first and last name stand in two columns (nameColumn = last
 *                       name; read as "Nachname, Vorname"), or null; left out of the JSON when null, so layouts
 *                       saved before it existed stay the same
 */
public record LayoutDto(String sheet, Integer dayHeaderRow, String firstDayColumn, Integer weekdayRow,
                        String nameColumn, Integer firstPersonRow, Integer lastPersonRow, Integer rowsPerPerson,
                        FieldDto title, FieldDto contract, FieldDto soll, FieldDto saldoVm, FieldDto ist,
                        FieldDto saldo, @JsonInclude(JsonInclude.Include.NON_NULL) String firstNameColumn) {

    /** One name column. */
    public LayoutDto(String sheet, Integer dayHeaderRow, String firstDayColumn, Integer weekdayRow, String nameColumn,
                     Integer firstPersonRow, Integer lastPersonRow, Integer rowsPerPerson, FieldDto title,
                     FieldDto contract, FieldDto soll, FieldDto saldoVm, FieldDto ist, FieldDto saldo) {
        this(sheet, dayHeaderRow, firstDayColumn, weekdayRow, nameColumn, firstPersonRow, lastPersonRow, rowsPerPerson,
                title, contract, soll, saldoVm, ist, saldo, null);
    }

    static final int MAX_ROWS_PER_PERSON = 10;

    /**
     * A value of the person's rows.
     *
     * @param column the column ("B")
     * @param row    1 = the person's first row (name row), 2 = the row below, …; null = any row of the person that
     *               looks like a contract ("38,50 Std./Woche"; only for the contract)
     */
    public record FieldDto(String column, Integer row) {
    }

    /** The layout as the PDL would describe it. */
    static LayoutDto of(Layout l) {
        return new LayoutDto(l.sheet(), l.dayHeaderRow() + 1, column(l.firstDayColumn()),
                l.weekdayRow() == null ? null : l.weekdayRow() + 1, column(l.nameColumn()), l.firstPersonRow() + 1,
                l.lastPersonRow() == null ? null : l.lastPersonRow() + 1, l.rowsPerPerson(),
                field(l.title()), field(l.contract()), field(l.soll()), field(l.saldoVm()), field(l.ist()), field(l.saldo()),
                l.firstNameColumn() == null ? null : column(l.firstNameColumn()));
    }

    /**
     * Everything wrong with it, field = "layout.nameColumn" etc. Only the shape is checked here; whether the
     * sheet exists and the days are there is checked when reading.
     */
    List<FieldProblemsException.Problem> problems() {
        List<FieldProblemsException.Problem> problems = new ArrayList<>();
        row(dayHeaderRow, "dayHeaderRow", "Zeile mit den Tagen", true, problems);
        columnProblem(firstDayColumn, "firstDayColumn", "Spalte von Tag 1", true, problems);
        row(weekdayRow, "weekdayRow", "Zeile mit den Wochentagen", false, problems);
        columnProblem(nameColumn, "nameColumn", "Spalte mit den Namen", true, problems);
        columnProblem(firstNameColumn, "firstNameColumn", "Spalte mit den Vornamen", false, problems);
        row(firstPersonRow, "firstPersonRow", "Erste Zeile der ersten Person", true, problems);
        row(lastPersonRow, "lastPersonRow", "Letzte Zeile der letzten Person", false, problems);
        if (rowsPerPerson != null && (rowsPerPerson < 1 || rowsPerPerson > MAX_ROWS_PER_PERSON)) {
            problems.add(problem("rowsPerPerson", "Zeilen pro Person: 1 bis %d".formatted(MAX_ROWS_PER_PERSON)));
        }
        if (problems.isEmpty()) {
            if (firstPersonRow <= dayHeaderRow) {
                problems.add(problem("firstPersonRow", "Die erste Person muss unter der Zeile mit den Tagen stehen"));
            }
            if (weekdayRow != null && weekdayRow.equals(dayHeaderRow)) {
                problems.add(problem("weekdayRow", "Die Wochentage müssen in einer anderen Zeile stehen als die Tage"));
            }
            if (lastPersonRow != null && lastPersonRow < firstPersonRow) {
                problems.add(problem("lastPersonRow", "Die letzte Zeile darf nicht über der ersten Person liegen"));
            }
            if (index(nameColumn) == index(firstDayColumn)) {
                problems.add(problem("nameColumn", "Namen und Tag 1 können nicht in derselben Spalte stehen"));
            }
            if (firstNameColumn != null && !firstNameColumn.isBlank() && index(firstNameColumn) >= 0) {
                if (index(firstNameColumn) == index(nameColumn)) {
                    problems.add(problem("firstNameColumn", "Vornamen und Nachnamen müssen in verschiedenen Spalten stehen"));
                } else if (index(firstNameColumn) == index(firstDayColumn)) {
                    problems.add(problem("firstNameColumn", "Vornamen und Tag 1 können nicht in derselben Spalte stehen"));
                }
            }
        }
        field(title, "title", "Titel", false, problems);
        field(contract, "contract", "Vertrag", true, problems);
        field(soll, "soll", "Soll", false, problems);
        field(saldoVm, "saldoVm", "Saldo VM", false, problems);
        field(ist, "ist", "Ist", false, problems);
        field(saldo, "saldo", "Saldo", false, problems);
        return problems;
    }

    /** The layout to read with; call only when {@link #problems()} is empty. */
    Layout toLayout(String sheetName, YearMonth month) {
        return new Layout(sheetName, month, dayHeaderRow - 1, index(firstDayColumn),
                weekdayRow == null ? null : weekdayRow - 1, index(nameColumn), firstPersonRow - 1,
                lastPersonRow == null ? null : lastPersonRow - 1, rowsPerPerson,
                field(title), field(contract), field(soll), field(saldoVm), field(ist), field(saldo),
                firstNameColumn == null || firstNameColumn.isBlank() ? null : index(firstNameColumn));
    }

    // ---- checks ----

    private static void row(Integer row, String path, String label, boolean required,
                            List<FieldProblemsException.Problem> problems) {
        if (row == null) {
            if (required) {
                problems.add(problem(path, label + ": bitte angeben"));
            }
        } else if (row < 1 || row > 1_048_576) {
            problems.add(problem(path, label + ": keine gültige Zeilennummer"));
        }
    }

    private static void columnProblem(String column, String path, String label, boolean required,
                                      List<FieldProblemsException.Problem> problems) {
        if (column == null || column.isBlank()) {
            if (required) {
                problems.add(problem(path, label + ": bitte angeben"));
            }
        } else if (index(column) < 0) {
            problems.add(problem(path, label + ": „%s“ ist keine Spalte (z. B. A, B, AF)".formatted(column.strip())));
        }
    }

    private void field(FieldDto field, String path, String label, boolean anyRowAllowed,
                       List<FieldProblemsException.Problem> problems) {
        if (field == null) {
            return;
        }
        columnProblem(field.column(), path + ".column", label + ", Spalte", true, problems);
        if (field.row() == null) {
            if (!anyRowAllowed) {
                problems.add(problem(path + ".row", label + ", Zeile: bitte angeben (1 = Zeile mit dem Namen)"));
            }
        } else if (field.row() < 1 || field.row() > (rowsPerPerson == null ? MAX_ROWS_PER_PERSON : rowsPerPerson)) {
            problems.add(problem(path + ".row", rowsPerPerson == null
                    ? label + ", Zeile: 1 bis %d (1 = Zeile mit dem Namen)".formatted(MAX_ROWS_PER_PERSON)
                    : label + ", Zeile: 1 bis %d, so viele Zeilen hat jede Person".formatted(rowsPerPerson)));
        }
    }

    private static FieldProblemsException.Problem problem(String path, String message) {
        return new FieldProblemsException.Problem("layout." + path, message);
    }

    // ---- conversion ----

    /** "A" -> 0, "af" -> 31; -1 if it is no column (Excel has A..XFD). */
    static int index(String column) {
        String c = column == null ? "" : column.strip().toUpperCase(Locale.ROOT);
        if (!c.matches("[A-Z]{1,3}")) {
            return -1;
        }
        int index = CellReference.convertColStringToIndex(c);
        return index > 16_383 ? -1 : index;
    }

    static String column(int index) {
        return CellReference.convertNumToColString(index);
    }

    private static FieldDto field(Layout.Field f) {
        return f == null ? null : new FieldDto(column(f.column()), f.rowOffset() == null ? null : f.rowOffset() + 1);
    }

    private static Layout.Field field(FieldDto f) {
        return f == null ? null : new Layout.Field(index(f.column()), f.row() == null ? null : f.row() - 1);
    }
}
