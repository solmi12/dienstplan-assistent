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
import java.util.stream.Collectors;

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
 * Writes a plan as an .xlsx shaped like the printed MediFox plan: one row per worker, one column
 * per day, codes in the cells ("F6 AB"), Soll / Ist / Saldo at the right, the legend below.
 *
 * <p>ASSUMPTION: the real MediFox Excel layout is not known yet. All layout decisions are in this
 * class (row/column constants below), so it can be adapted once a real export with fake names exists.
 */
final class MediFoxExcelWriter {

    static final String SHEET_NAME = "Dienstplan";
    static final int HEADER_ROW = 3;          // "Nr | Name | Qualifikation | Std./Woche | Bereich | 1 | 2 | ..."
    static final int WEEKDAY_ROW = 4;         // "Di | Mi | Do | ..."
    static final int FIRST_WORKER_ROW = 5;
    static final int FIRST_DAY_COLUMN = 5;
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

    private MediFoxExcelWriter() {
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
        MediFoxExcelWriter writer = new MediFoxExcelWriter();
        writer.fill(plan);
        try (OutputStream out = Files.newOutputStream(file); Workbook wb = writer.workbook) {
            wb.write(out);
        }
    }

    private void fill(FakePlan plan) {
        Sheet sheet = workbook.createSheet(SHEET_NAME);
        List<LocalDate> days = plan.days();
        String monthName = plan.month().getMonth().getDisplayName(TextStyle.FULL, Locale.GERMAN);

        text(sheet, 0, 0, "Dienstplan " + monthName + " " + plan.month().getYear(), bold);
        text(sheet, 1, 0, HOME_NAME, null);

        String[] fixedHeaders = {"Nr", "Name", "Qualifikation", "Std./Woche", "Bereich"};
        for (int c = 0; c < fixedHeaders.length; c++) {
            text(sheet, HEADER_ROW, c, fixedHeaders[c], header);
        }
        int sollColumn = FIRST_DAY_COLUMN + days.size();
        for (LocalDate day : days) {
            int c = FIRST_DAY_COLUMN + day.getDayOfMonth() - 1;
            CellStyle style = FakePlan.isWeekend(day) ? weekendHeader : header;
            numberCell(sheet, HEADER_ROW, c, day.getDayOfMonth(), style);
            text(sheet, WEEKDAY_ROW, c, FakePlan.weekdayShort(day), style);
        }
        text(sheet, HEADER_ROW, sollColumn, "Soll", header);
        text(sheet, HEADER_ROW, sollColumn + 1, "Ist", header);
        text(sheet, HEADER_ROW, sollColumn + 2, "Saldo", header);

        int r = FIRST_WORKER_ROW;
        for (Worker w : plan.workers()) {
            numberCell(sheet, r, 0, w.id(), plainCell);
            text(sheet, r, 1, w.name(), plainCell);
            text(sheet, r, 2, w.qualification().label, plainCell);
            numberCell(sheet, r, 3, w.weeklyHours(), number);
            text(sheet, r, 4, w.buildings().stream().map(Enum::name).collect(Collectors.joining("/")), plainCell);
            for (LocalDate day : days) {
                Entry e = plan.get(w, day);
                text(sheet, r, FIRST_DAY_COLUMN + day.getDayOfMonth() - 1, e.cellText(), styleFor(e));
            }
            numberCell(sheet, r, sollColumn, round(plan.sollHours(w)), number);
            numberCell(sheet, r, sollColumn + 1, round(plan.istHours(w)), number);
            numberCell(sheet, r, sollColumn + 2, round(plan.saldo(w)), number);
            r++;
        }

        r += 2;
        text(sheet, r++, 1, LEGEND_TITLE, bold);
        String[] legendHeaders = {"Kürzel", "Bezeichnung", "Beginn", "Ende", "Pause (min)", "Stunden"};
        for (int c = 0; c < legendHeaders.length; c++) {
            text(sheet, r, 1 + c, legendHeaders[c], header);
        }
        r++;
        for (ShiftCode code : FakeLegend.ALL) {
            text(sheet, r, 1, code.code(), plainCell);
            text(sheet, r, 2, code.label(), plainCell);
            text(sheet, r, 3, code.hasTimes() ? code.start().toString() : "", plainCell);
            text(sheet, r, 4, code.hasTimes() ? code.end().toString() : "", plainCell);
            numberCell(sheet, r, 5, code.breakMinutes(), plainCell);
            if (code.hours() != null) {
                numberCell(sheet, r, 6, code.hours(), number);
            } else {
                text(sheet, r, 6, "Tagessoll", plainCell);
            }
            r++;
        }
        text(sheet, r + 1, 1, "Ort: AB = Altbau, NB = Neubau", null);

        sheet.setColumnWidth(1, 20 * 256);
        sheet.setColumnWidth(2, 18 * 256);
        for (int c = FIRST_DAY_COLUMN; c < sollColumn; c++) {
            sheet.setColumnWidth(c, 7 * 256);
        }
        sheet.createFreezePane(FIRST_DAY_COLUMN, FIRST_WORKER_ROW);
    }

    private CellStyle styleFor(Entry e) {
        if (e.code() == FakeLegend.WF) {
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
