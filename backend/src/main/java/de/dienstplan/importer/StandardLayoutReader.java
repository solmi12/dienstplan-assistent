package de.dienstplan.importer;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

import de.dienstplan.importer.ImportedMonth.Problem;

/**
 * Reads a plan as Excel into an {@link ImportedMonth}. Pure: no database, no lookups. Three steps:
 * the workbook as plain cells ({@link SheetGrid}), where everything is ({@link LayoutDetector} -> {@link Layout}),
 * and the people and days ({@link GridReader}).
 *
 * <p>ASSUMPTION (2026-11-26): the only layout known so far follows docs/test-dienstplan-2026-12.xlsx, a test
 * file built like the printed "Gesamtplanung" of the standard layout; a real export may differ (import of any layout: user
 * decision, steps B-E):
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
public final class StandardLayoutReader {

    /** The error when the file names no month; the PDL may then give it ({@link #read(InputStream, YearMonth)}). */
    public static final String MONTH_NOT_FOUND = "Monat und Jahr nicht gefunden (z. B. \"Dezember 2026\" in der Überschrift)";

    private final LayoutDetector detector = new LayoutDetector();

    /**
     * What was read, with how: the layout used (null if none was found) and the sheet read (null if the file is
     * no readable Excel), so the PDL can be shown the sheet and correct the layout.
     *
     * @param savedIndex index of the saved layout that was used, or -1 (found by the app, shown by the PDL, none)
     */
    record Reading(ImportedMonth month, Layout layout, SheetGrid grid, List<SheetGrid> sheets, int savedIndex) {

        Reading(ImportedMonth month, Layout layout, SheetGrid grid, List<SheetGrid> sheets) {
            this(month, layout, grid, sheets, -1);
        }

        /** Every sheet of the file, in order. */
        List<String> sheetNames() {
            return sheets.stream().map(SheetGrid::name).toList();
        }

        /** The sheet with this name, or null. */
        SheetGrid sheet(String name) {
            return sheets.stream().filter(sheet -> sheet.name().equals(name)).findFirst().orElse(null);
        }
    }

    /** Reads the file. Never throws for content problems: they are in {@link ImportedMonth#problems()}. */
    public ImportedMonth read(InputStream in) {
        return read(in, null);
    }

    /**
     * Same, but if the file names no month, {@code monthIfMissing} is used (the PDL's answer).
     * A month in the file always wins.
     */
    public ImportedMonth read(InputStream in, YearMonth monthIfMissing) {
        return read(in, monthIfMissing, null).month();
    }

    /**
     * Same, with the layout the PDL showed ({@link LayoutDto}, already checked with {@link LayoutDto#problems()});
     * null = the app finds it.
     */
    Reading read(InputStream in, YearMonth monthIfMissing, LayoutDto shown) {
        return read(in, monthIfMissing, shown, List.of());
    }

    /**
     * Same, and when the app cannot read the file itself (and the PDL showed no layout), the saved layouts are tried
     * in the given order (step C); the first that reads the file without errors is used. A saved layout whose sheet
     * the file does not have is tried on the sheet the app picks (sheet names often carry the month). If none
     * fits, the result is the app's own failed attempt. The month is asked first: without one nothing is tried.
     *
     * @param saved layouts the PDL showed for earlier files, all valid ({@link LayoutDto#problems()} empty)
     */
    Reading read(InputStream in, YearMonth monthIfMissing, LayoutDto shown, List<LayoutDto> saved) {
        List<SheetGrid> sheets;
        // as before step A: anything that fails while opening means the file cannot be read
        try (Workbook workbook = WorkbookFactory.create(in)) {
            sheets = SheetGrid.of(workbook);
        } catch (IOException | RuntimeException notExcel) {
            return new Reading(failed("Die Datei ist keine lesbare Excel-Datei (.xlsx oder .xls)"), null, null, List.of());
        }
        if (sheets.isEmpty()) {
            return new Reading(failed("Die Datei hat kein Tabellenblatt"), null, null, List.of());
        }
        if (shown == null) {
            LayoutDetector.Detection detection = detector.detect(sheets, monthIfMissing);
            Reading own = detection.layout() == null
                    ? new Reading(failed(detection.error()), null, detection.grid(), sheets)
                    : new Reading(new GridReader(detection.grid(), detection.layout()).read(), detection.layout(),
                            detection.grid(), sheets);
            if (!own.month().hasErrors() || MONTH_NOT_FOUND.equals(detection.error())) {
                return own;
            }
            for (int i = 0; i < saved.size(); i++) {
                Reading reading = withSaved(sheets, saved.get(i), monthIfMissing, i);
                if (reading != null) {
                    return reading;
                }
            }
            return own;
        }
        SheetGrid grid = shown.sheet() == null ? LayoutDetector.defaultSheet(sheets)
                : sheets.stream().filter(sheet -> sheet.name().equals(shown.sheet())).findFirst().orElse(null);
        if (grid == null) {
            return new Reading(failed("Tabellenblatt „%s“ gibt es in der Datei nicht".formatted(shown.sheet())), null,
                    LayoutDetector.defaultSheet(sheets), sheets);
        }
        YearMonth month = LayoutDetector.findMonth(grid);
        if (month == null) {
            month = LayoutDetector.monthOfDates(grid, shown.dayHeaderRow() - 1);
        }
        if (month == null) {
            month = monthIfMissing;
        }
        if (month == null) {
            return new Reading(failed(MONTH_NOT_FOUND), null, grid, sheets);
        }
        Layout layout = shown.toLayout(grid.name(), month);
        return new Reading(new GridReader(grid, layout).read(), layout, grid, sheets);
    }

    /** The file read with a saved layout, or null if it does not fit (no month, or any error). */
    private static Reading withSaved(List<SheetGrid> sheets, LayoutDto saved,
                                     YearMonth monthIfMissing, int index) {
        SheetGrid grid = sheets.stream().filter(sheet -> sheet.name().equals(saved.sheet())).findFirst()
                .orElse(LayoutDetector.defaultSheet(sheets));
        YearMonth month = LayoutDetector.findMonth(grid);
        if (month == null) {
            month = LayoutDetector.monthOfDates(grid, saved.dayHeaderRow() - 1);
        }
        if (month == null) {
            month = monthIfMissing;
        }
        if (month == null) {
            return null;
        }
        Layout layout = saved.toLayout(grid.name(), month);
        ImportedMonth read = new GridReader(grid, layout).read();
        return read.hasErrors() || read.people().isEmpty() ? null : new Reading(read, layout, grid, sheets, index);
    }

    private static ImportedMonth failed(String message) {
        return new ImportedMonth(null, List.of(), List.of(), List.of(new Problem(Problem.Level.ERROR, null, message)));
    }

    /** "169.4", "169,40", "-3,75", "1.234,50". */
    static BigDecimal parse(String text) {
        return GridReader.parse(text);
    }
}
