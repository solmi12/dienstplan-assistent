package de.dienstplan.devdata;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Writes a plan as an .xlsx in the layout {@link de.dienstplan.importer.StandardLayoutReader} reads (built
 * like the printed "Gesamtplanung" of the standard layout, same as docs/test-dienstplan-2026-12.xlsx): three rows per
 * worker, one column per day, Soll / Saldo VM in column B, Ist and Saldo at the right, the legend below.
 * <ul>
 *   <li>Row 1: name | Soll | code per day | Ist | Saldo</li>
 *   <li>Row 2: title | Saldo VM | station per day (AB / NB) for care shifts</li>
 *   <li>Row 3: contract, e.g. "38,50 Std./Woche"</li>
 * </ul>
 *
 * <p>ASSUMPTION: the real Excel layout of the standard export is not known yet. All layout decisions are in this
 * class (row/column constants below), so it can be adapted once a real export with fake names exists.
 */
final class StandardLayoutExcelWriter {

    static final String SHEET_NAME = "Dienstplan";
    static final int HEADER_ROW = 3;          // "Mitarbeiter / Qualifikation / Vertrag | Soll / Saldo VM | 1 | 2 | ... | Ist | Saldo"
    static final int WEEKDAY_ROW = 4;         // "Di | Mi | Do | ..."
    static final int FIRST_WORKER_ROW = 5;
    static final int ROWS_PER_WORKER = 3;
    static final int SOLL_COLUMN = 1;
    static final int FIRST_DAY_COLUMN = 2;
    static final String LEGEND_TITLE = "Legende";

    private static final String HOME_NAME = "Seniorenzentrum Musterstadt (TESTDATEN, keine echten Personen)";

    private final Workbook workbook = new XSSFWorkbook();
    private final CellStyle bold;
    private final CellStyle header;
    private final CellStyle weekendHeader;
    private final CellStyle number;
    private final Map<ShiftCategory, CellStyle> categoryStyles = new EnumMap<>(ShiftCategory.class);
    private final CellStyle wishStyle;
    private final CellStyle plainCell;

    private StandardLayoutExcelWriter() {
        Font boldFont = workbook.createFont();
        boldFont.setBold(true);
        bold = workbook.createCellStyle();
        bold.setFont(boldFont);
        header = bordered(null);
        header.setFont(boldFont);
        weekendHeader = bordered(IndexedColors.GREY_25_PERCENT);
        weekendHeader.setFont(boldFont);
        number = bordered(null);
        number.setDataFormat(workbook.createDataFormat().getFormat("0.00"));
        categoryStyles.put(ShiftCategory.FRUEH, bordered(IndexedColors.LIGHT_YELLOW));
        categoryStyles.put(ShiftCategory.SPAET, bordered(IndexedColors.LIGHT_ORANGE));
        categoryStyles.put(ShiftCategory.NACHT, bordered(IndexedColors.PALE_BLUE));
        categoryStyles.put(ShiftCategory.VERWALTUNG, bordered(IndexedColors.GREY_25_PERCENT));
        categoryStyles.put(ShiftCategory.SCHULE, bordered(IndexedColors.LAVENDER));
        categoryStyles.put(ShiftCategory.ABWESEND, bordered(IndexedColors.LIGHT_GREEN));
        wishStyle = bordered(IndexedColors.ROSE);
        plainCell = bordered(null);
    }

    static void write(FakePlan plan, Path file) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        StandardLayoutExcelWriter writer = new StandardLayoutExcelWriter();
        writer.fill(plan);
        try (OutputStream out = Files.newOutputStream(file); Workbook wb = writer.workbook) {
            wb.write(out);
        }
    }

    /** First row of the worker's block (0-based). */
    static int firstRowOf(int workerIndex) {
        return FIRST_WORKER_ROW + workerIndex * ROWS_PER_WORKER;
    }

    private void fill(FakePlan plan) {
        Sheet sheet = workbook.createSheet(SHEET_NAME);
        List<LocalDate> days = plan.days();
        String monthName = plan.month().getMonth().getDisplayName(TextStyle.FULL, Locale.GERMAN);

        text(sheet, 0, 0, "Gesamtplanung Pflege " + monthName + " " + plan.month().getYear(), bold);
        text(sheet, 1, 0, HOME_NAME, null);

        text(sheet, HEADER_ROW, 0, "Mitarbeiter / Qualifikation / Vertrag", header);
        text(sheet, HEADER_ROW, SOLL_COLUMN, "Soll / Saldo VM", header);
        int istColumn = FIRST_DAY_COLUMN + days.size();
        for (LocalDate day : days) {
            int c = FIRST_DAY_COLUMN + day.getDayOfMonth() - 1;
            CellStyle style = FakePlan.isWeekend(day) ? weekendHeader : header;
            numberCell(sheet, HEADER_ROW, c, day.getDayOfMonth(), style);
            text(sheet, WEEKDAY_ROW, c, FakePlan.weekdayShort(day), style);
        }
        text(sheet, HEADER_ROW, istColumn, "Ist", header);
        text(sheet, HEADER_ROW, istColumn + 1, "Saldo", header);

        int r = FIRST_WORKER_ROW;
        for (Worker w : plan.workers()) {
            double soll = round(plan.sollHours(w));
            double saldoVm = round(w.saldoCarryOver());
            double ist = round(plan.istHours(w));
            text(sheet, r, 0, w.name(), plainCell);
            numberCell(sheet, r, SOLL_COLUMN, soll, number);
            text(sheet, r + 1, 0, w.qualification().label, plainCell);
            numberCell(sheet, r + 1, SOLL_COLUMN, saldoVm, number);
            text(sheet, r + 2, 0, String.format(Locale.GERMANY, "%.2f Std./Woche", w.weeklyHours()), plainCell);
            for (LocalDate day : days) {
                Entry e = plan.get(w, day);
                int c = FIRST_DAY_COLUMN + day.getDayOfMonth() - 1;
                text(sheet, r, c, e.code().code(), styleFor(e));
                if (e.building() != null) {
                    text(sheet, r + 1, c, e.building().name(), plainCell);
                }
            }
            numberCell(sheet, r, istColumn, ist, number);
            // Saldo from the rounded values, so Saldo VM + Ist - Soll adds up exactly as on the print
            numberCell(sheet, r, istColumn + 1, round(saldoVm + ist - soll), number);
            r += ROWS_PER_WORKER;
        }

        r += 2;
        text(sheet, r++, 1, LEGEND_TITLE, bold);
        String[] legendHeaders = {"Kürzel", "Bezeichnung", "Beginn", "Ende", "Pause (min)", "Stunden"};
        for (int c = 0; c < legendHeaders.length; c++) {
            text(sheet, r, 1 + c, legendHeaders[c], header);
        }
        r++;
        for (ShiftCode code : CsvLegend.ALL) {
            text(sheet, r, 1, code.code(), plainCell);
            text(sheet, r, 2, code.label(), plainCell);
            // Legend values exactly as written in docs/shift-codes.csv (GD has two time ranges).
            text(sheet, r, 3, code.startText(), plainCell);
            text(sheet, r, 4, code.endText(), plainCell);
            text(sheet, r, 5, code.breakText(), plainCell);
            text(sheet, r, 6, code.hoursText(), plainCell);
            r++;
        }
        text(sheet, r + 1, 1, "Ort: AB = Altbau, NB = Neubau", null);

        sheet.setColumnWidth(0, 28 * 256);
        sheet.setColumnWidth(SOLL_COLUMN, 12 * 256);
        for (int c = FIRST_DAY_COLUMN; c < istColumn; c++) {
            sheet.setColumnWidth(c, 6 * 256);
        }
        sheet.createFreezePane(FIRST_DAY_COLUMN, FIRST_WORKER_ROW);
    }

    private CellStyle styleFor(Entry e) {
        if (e.code() == CsvLegend.WF) {
            return wishStyle;
        }
        return categoryStyles.getOrDefault(e.code().category(), plainCell);
    }

    private CellStyle bordered(IndexedColors fill) {
        CellStyle style = workbook.createCellStyle();
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        style.setAlignment(HorizontalAlignment.CENTER);
        if (fill != null) {
            style.setFillForegroundColor(fill.getIndex());
            style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        }
        return style;
    }

    private static Cell cell(Sheet sheet, int row, int column) {
        Row r = sheet.getRow(row) != null ? sheet.getRow(row) : sheet.createRow(row);
        return r.createCell(column);
    }

    private static void text(Sheet sheet, int row, int column, String value, CellStyle style) {
        Cell c = cell(sheet, row, column);
        c.setCellValue(value);
        if (style != null) {
            c.setCellStyle(style);
        }
    }

    private static void numberCell(Sheet sheet, int row, int column, double value, CellStyle style) {
        Cell c = cell(sheet, row, column);
        c.setCellValue(value);
        c.setCellStyle(style);
    }

    private static double round(double value) {
        return Math.round(value * 100) / 100.0;
    }
}
