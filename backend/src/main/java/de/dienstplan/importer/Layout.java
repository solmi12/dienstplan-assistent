package de.dienstplan.importer;

import java.time.YearMonth;

/**
 * Where everything is in a plan sheet (import of any layout, step A: the MediFox print as before). Positions are
 * 0-based; a field that the file does not have is null.
 *
 * @param sheet          name of the sheet to read
 * @param month          the month of the plan
 * @param dayHeaderRow   the row with the day numbers 1..n
 * @param firstDayColumn the column of day 1 (day numbers are read from here to the right)
 * @param weekdayRow     the row with Mo, Di, ... ("Fe" = holiday) used to check the month, or null
 * @param nameColumn     the column with the person's name (first row of the block)
 * @param firstPersonRow the first row that may start a person
 * @param title          where the title is, or null
 * @param contract       where the contract text ("38,50 Std./Woche") is, or null
 * @param soll           where Soll is, or null; saldoVm, ist, saldo the same
 */
record Layout(String sheet, YearMonth month, int dayHeaderRow, int firstDayColumn, Integer weekdayRow, int nameColumn,
              int firstPersonRow, Field title, Field contract, Field soll, Field saldoVm, Field ist, Field saldo) {

    /**
     * A value of the person's block: column, and row inside the block (0 = the name row).
     * rowOffset null = any row of the block from the third on whose text looks like it (MediFox contract row).
     */
    record Field(int column, Integer rowOffset) {
    }
}
