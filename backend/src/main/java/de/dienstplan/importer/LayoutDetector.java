package de.dienstplan.importer;

import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the {@link Layout} of a plan sheet. Pure: no database. Step A knows one layout, the standard layout print
 * (docs/test-dienstplan-2026-12.xlsx, a TEST ASSUMPTION, see {@link StandardLayoutReader}):
 * <ul>
 *   <li>Sheet "Dienstplan", else the first sheet. Month and year in the first rows ("… Dezember 2026").</li>
 *   <li>Header row = the first row with the day numbers 1 and 2 next to each other; the weekday row below it.
 *       "Soll" (contained), "Ist" and "Saldo" (exactly) in the header row.</li>
 *   <li>Name in column A; the title below it; the contract in a later row of the block ("… Std./Woche");
 *       Saldo VM below Soll.</li>
 * </ul>
 */
final class LayoutDetector {

    static final List<String> MONTHS = List.of("januar", "februar", "märz", "april", "mai", "juni", "juli",
            "august", "september", "oktober", "november", "dezember");
    private static final Pattern MONTH_YEAR = Pattern.compile(
            "(?i)\\b(" + String.join("|", MONTHS) + ")\\s+(\\d{4})\\b");
    private static final String SHEET = "Dienstplan";

    /** A layout, or why there is none (an ERROR for the PDL). */
    record Detection(SheetGrid grid, Layout layout, String error) {
    }

    /** @param monthIfMissing the PDL's answer when the file names no month; a month in the file always wins */
    Detection detect(List<SheetGrid> sheets, YearMonth monthIfMissing) {
        SheetGrid grid = defaultSheet(sheets);
        YearMonth month = findMonth(grid);
        if (month == null) {
            month = monthIfMissing;
        }
        if (month == null) {
            return new Detection(grid, null, StandardLayoutReader.MONTH_NOT_FOUND);
        }
        int[] header = findHeader(grid);
        if (header == null) {
            return new Detection(grid, null, "Kopfzeile mit den Tagen 1, 2, 3, … nicht gefunden");
        }
        int headerRow = header[0];
        int soll = columnContaining(grid, headerRow, "soll");
        int ist = columnExactly(grid, headerRow, "ist");
        int saldo = columnExactly(grid, headerRow, "saldo");
        Layout layout = new Layout(grid.name(), month, headerRow, header[1], headerRow + 1, 0, headerRow + 2,
                new Layout.Field(0, 1), new Layout.Field(0, null),
                soll < 0 ? null : new Layout.Field(soll, 0), soll < 0 ? null : new Layout.Field(soll, 1),
                ist < 0 ? null : new Layout.Field(ist, 0), saldo < 0 ? null : new Layout.Field(saldo, 0));
        return new Detection(grid, layout, null);
    }

    /** "Dienstplan", else the first sheet. */
    static SheetGrid defaultSheet(List<SheetGrid> sheets) {
        return sheets.stream().filter(s -> s.name().equals(SHEET)).findFirst().orElse(sheets.getFirst());
    }

    /** "… Dezember 2026" in the first rows, else in the sheet name ("Dezember 2026"), or null. */
    static YearMonth findMonth(SheetGrid grid) {
        for (int r = 0; r <= Math.min(10, grid.lastRow()); r++) {
            for (SheetGrid.GridCell cell : grid.row(r)) {
                YearMonth month = monthIn(cell.text());
                if (month != null) {
                    return month;
                }
            }
        }
        return monthIn(grid.name());
    }

    /**
     * The month of the day header when the days are written as dates (and no text names the month): the month all
     * dates of that row share, or null (no dates, or dates of different months).
     *
     * @param row 0-based row of the days
     */
    static YearMonth monthOfDates(SheetGrid grid, int row) {
        YearMonth found = null;
        for (SheetGrid.GridCell cell : grid.row(row)) {
            if (cell.date() == null) {
                continue;
            }
            YearMonth month = YearMonth.from(cell.date());
            if (found != null && !found.equals(month)) {
                return null;
            }
            found = month;
        }
        return found;
    }

    private static YearMonth monthIn(String text) {
        Matcher m = MONTH_YEAR.matcher(text);
        return m.find()
                ? YearMonth.of(Integer.parseInt(m.group(2)), MONTHS.indexOf(m.group(1).toLowerCase(Locale.GERMAN)) + 1)
                : null;
    }

    /** The first row with the day numbers 1 and 2 next to each other: {row, column of the 1}, or null. */
    private static int[] findHeader(SheetGrid grid) {
        for (int r = 0; r <= Math.min(30, grid.lastRow()); r++) {
            for (int c = 0; c < grid.width(r); c++) {
                if ("1".equals(grid.text(r, c)) && "2".equals(grid.text(r, c + 1))) {
                    return new int[] {r, c};
                }
            }
        }
        return null;
    }

    private static int columnContaining(SheetGrid grid, int r, String word) {
        for (int c = 0; c < grid.width(r); c++) {
            if (grid.text(r, c).toLowerCase(Locale.GERMAN).contains(word)) {
                return c;
            }
        }
        return -1;
    }

    private static int columnExactly(SheetGrid grid, int r, String word) {
        for (int c = 0; c < grid.width(r); c++) {
            if (grid.text(r, c).equalsIgnoreCase(word)) {
                return c;
            }
        }
        return -1;
    }
}
