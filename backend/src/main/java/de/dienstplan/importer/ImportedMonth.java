package de.dienstplan.importer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * What the reader found in one MediFox plan, exactly as written; nothing is looked up or calculated
 * yet. Codes and marks are raw text: whether "AB" is a station or "FW" a mark is decided when saving.
 *
 * @param holidays days the header marks as holiday ("Fe")
 * @param problems everything not understood; an ERROR means the file cannot be imported
 */
public record ImportedMonth(YearMonth month, List<LocalDate> holidays, List<Person> people, List<Problem> problems) {

    public ImportedMonth {
        holidays = List.copyOf(holidays);
        people = List.copyOf(people);
        problems = List.copyOf(problems);
    }

    public boolean hasErrors() {
        return problems.stream().anyMatch(p -> p.level() == Problem.Level.ERROR);
    }

    /**
     * One person's block (3 rows on the plan).
     *
     * @param name         "Nachname, Vorname" as written
     * @param title        free text from the plan ("Pflegefachkraft", "PDL"), or null; never used by the rules
     * @param contractText contract as written, e.g. "38.50 Std./Woche", or null
     * @param contract     the contract understood from that text, or null if not understood
     * @param soll         Soll hours of the month (read, never calculated), or null
     * @param saldoVm      balance from last month, or null
     * @param ist          Ist hours as printed, or null
     * @param saldo        Saldo as printed, or null
     * @param row          first row of the block in the sheet (1-based, as Excel shows it)
     */
    public record Person(String name, String title, String contractText, Contract contract, BigDecimal soll,
                         BigDecimal saldoVm, BigDecimal ist, BigDecimal saldo, List<Day> days, int row) {

        public Person {
            days = List.copyOf(days);
        }
    }

    /** Contract hours as written, per WOCHE or JAHR. */
    public record Contract(BigDecimal hours, Period period) {

        public enum Period { WOCHE, JAHR }
    }

    /**
     * One day of a person.
     *
     * @param code  the shift code from the first row (F6, X, UR, ...), or null if the cell is empty
     * @param marks text from the rows below (station AB / NB, FW, ...), in row order
     * @param cell  the code cell, e.g. "C12", for messages
     * @param colour the code cell's fill "RRGGBB" when it has no text and the colour is not just decoration of the
     *               row, column or header (step D: counts as frei unless the PDL picks a code for the colour), else null
     */
    public record Day(LocalDate date, String code, List<String> marks, String cell, String colour) {

        public Day {
            marks = List.copyOf(marks);
        }

        public Day(LocalDate date, String code, List<String> marks, String cell) {
            this(date, code, marks, cell, null);
        }
    }

    /**
     * Something the reader could not understand.
     *
     * @param cell the cell, e.g. "B13", or null for the whole file
     */
    public record Problem(Level level, String cell, String message) {

        public enum Level { ERROR, WARNING }
    }
}
