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
 * file built like the printed MediFox "Gesamtplanung"; a real export may differ (import of any layout: user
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
public final class MediFoxPlanReader {

    /** The error when the file names no month; the PDL may then give it ({@link #read(InputStream, YearMonth)}). */
    public static final String MONTH_NOT_FOUND = "Monat und Jahr nicht gefunden (z. B. \"Dezember 2026\" in der Überschrift)";

    private final LayoutDetector detector = new LayoutDetector();

    /** Reads the file. Never throws for content problems: they are in {@link ImportedMonth#problems()}. */
    public ImportedMonth read(InputStream in) {
        return read(in, null);
    }

    /**
     * Same, but if the file names no month, {@code monthIfMissing} is used (the PDL's answer).
     * A month in the file always wins.
     */
    public ImportedMonth read(InputStream in, YearMonth monthIfMissing) {
        // as before step A: anything that fails while reading means the file cannot be read
        try (Workbook workbook = WorkbookFactory.create(in)) {
            List<SheetGrid> sheets = SheetGrid.of(workbook);
            LayoutDetector.Detection detection = detector.detect(sheets, monthIfMissing);
            if (detection.layout() == null) {
                return failed(detection.error());
            }
            return new GridReader(detection.grid(), detection.layout()).read();
        } catch (IOException | RuntimeException notExcel) {
            return failed("Die Datei ist keine lesbare Excel-Datei (.xlsx)");
        }
    }

    private static ImportedMonth failed(String message) {
        return new ImportedMonth(null, List.of(), List.of(), List.of(new Problem(Problem.Level.ERROR, null, message)));
    }

    /** "169.4", "169,40", "-3,75", "1.234,50". */
    static BigDecimal parse(String text) {
        return GridReader.parse(text);
    }
}
