package de.dienstplan.importer;

import java.time.YearMonth;

/**
 * Where everything is in a plan sheet: found by {@link LayoutDetector} (standard layout print) or shown by the PDL
 * ({@link LayoutDto}, import of any layout, step B). Positions are 0-based; a field that the file does not have
 * is null.
 *
 * @param sheet          name of the sheet to read
 * @param month          the month of the plan
 * @param dayHeaderRow   the row with the day numbers 1..n
 * @param firstDayColumn the column of day 1 (day numbers are read from here to the right)
 * @param weekdayRow     the row with Mo, Di, ... ("Fe" = holiday) used to check the month, or null
 * @param nameColumn     the column with the person's name (first row of the block)
 * @param firstPersonRow the first row that may start a person
 * @param lastPersonRow  the last row that may belong to a person (rows in between that are no person are
 *                       skipped), or null = a line that is no person ends the list
 * @param rowsPerPerson  every person has exactly this many rows, or null = standard layout rule (name row, the row below,
 *                       then contract rows and rows with an empty name cell)
 * @param title          where the title is, or null
 * @param contract       where the contract text ("38,50 Std./Woche") is, or null
 * @param soll           where Soll is, or null; saldoVm, ist, saldo the same
 * @param firstNameColumn the column with the first name when the file has first and last name in two columns
 *                       (then nameColumn = last name; the name is "Nachname, Vorname" as the standard layout writes it), or null
 */
record Layout(String sheet, YearMonth month, int dayHeaderRow, int firstDayColumn, Integer weekdayRow, int nameColumn,
              int firstPersonRow, Integer lastPersonRow, Integer rowsPerPerson, Field title, Field contract, Field soll,
              Field saldoVm, Field ist, Field saldo, Integer firstNameColumn) {

    /** One name column. */
    Layout(String sheet, YearMonth month, int dayHeaderRow, int firstDayColumn, Integer weekdayRow, int nameColumn,
           int firstPersonRow, Integer lastPersonRow, Integer rowsPerPerson, Field title, Field contract, Field soll,
           Field saldoVm, Field ist, Field saldo) {
        this(sheet, month, dayHeaderRow, firstDayColumn, weekdayRow, nameColumn, firstPersonRow, lastPersonRow,
                rowsPerPerson, title, contract, soll, saldoVm, ist, saldo, null);
    }

    /** Detected layouts: no last row, standard layout blocks. */
    Layout(String sheet, YearMonth month, int dayHeaderRow, int firstDayColumn, Integer weekdayRow, int nameColumn,
           int firstPersonRow, Field title, Field contract, Field soll, Field saldoVm, Field ist, Field saldo) {
        this(sheet, month, dayHeaderRow, firstDayColumn, weekdayRow, nameColumn, firstPersonRow, null, null, title,
                contract, soll, saldoVm, ist, saldo);
    }

    /**
     * A value of the person's block: column, and row inside the block (0 = the name row).
     * rowOffset null = any row of the block that looks like it (contract only; standard layout: from the third row on).
     */
    record Field(int column, Integer rowOffset) {
    }
}
