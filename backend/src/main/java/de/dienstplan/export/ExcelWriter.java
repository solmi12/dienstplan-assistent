package de.dienstplan.export;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * The plan as .xlsx: sheet "Dienstplan" (title, day numbers and weekdays, one row per person, weekends shaded,
 * days outside "Aktiv ab/bis" grey, balance as numbers) and sheet "Legende". Pure: bytes in memory.
 */
final class ExcelWriter {

    static final String SHEET = "Dienstplan";
    static final String LEGEND = "Legende";
    /** Columns before the days: name, group, station. */
    static final int FIRST_DAY = 3;
    /** Rows above the people: title, subtitle, empty, day numbers, weekdays. */
    static final int FIRST_PERSON = 5;

    private ExcelWriter() {
    }

    static byte[] write(PlanSheet plan) {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Styles st = new Styles(wb);
            Sheet s = wb.createSheet(SHEET);
            text(s, 0, 0, plan.title(), st.title);
            text(s, 1, 0, plan.subtitle(), null);

            Row days = s.createRow(3);
            Row weekdays = s.createRow(4);
            String[] head = {"Name", "Gruppe", "Station"};
            for (int c = 0; c < head.length; c++) {
                cell(days, c, head[c], st.header);
                cell(weekdays, c, "", st.header);
            }
            int c = FIRST_DAY;
            for (LocalDate d : plan.days()) {
                boolean weekend = PlanSheet.weekend(d);
                Cell day = days.createCell(c);
                day.setCellValue(d.getDayOfMonth());
                day.setCellStyle(weekend ? st.headerWeekend : st.header);
                cell(weekdays, c, PlanSheet.weekday(d), weekend ? st.headerWeekend : st.header);
                s.setColumnWidth(c, 6 * 256);
                c++;
            }
            String[] balance = {"Soll", "Saldo VM", "Ist", "Saldo"};
            for (int i = 0; i < balance.length; i++) {
                cell(days, c + i, balance[i], st.header);
                cell(weekdays, c + i, "", st.header);
                s.setColumnWidth(c + i, 10 * 256);
            }

            int r = FIRST_PERSON;
            for (PlanSheet.Row p : plan.rows()) {
                Row row = s.createRow(r++);
                cell(row, 0, p.name(), st.cell);
                cell(row, 1, p.group(), st.cell);
                cell(row, 2, p.station(), st.centered);
                for (int i = 0; i < plan.days().size(); i++) {
                    CellStyle style = p.outside().get(i) ? st.outside : PlanSheet.weekend(plan.days().get(i)) ? st.weekend : st.centered;
                    cell(row, FIRST_DAY + i, p.cells().get(i), style);
                }
                int b = FIRST_DAY + plan.days().size();
                number(row, b, p.soll(), st.number);
                number(row, b + 1, p.saldoVm(), st.number);
                number(row, b + 2, p.ist(), st.number);
                number(row, b + 3, p.saldo(), st.number);
            }
            s.setColumnWidth(0, 28 * 256);
            s.setColumnWidth(1, 13 * 256);
            s.setColumnWidth(2, 8 * 256);
            s.createFreezePane(FIRST_DAY, FIRST_PERSON);
            s.setRepeatingRows(new org.apache.poi.ss.util.CellRangeAddress(3, 4, -1, -1));
            s.getPrintSetup().setLandscape(true);
            s.getPrintSetup().setPaperSize(PrintSetup.A4_PAPERSIZE);
            s.setFitToPage(true);
            s.getPrintSetup().setFitWidth((short) 1);
            s.getPrintSetup().setFitHeight((short) 0);

            Sheet l = wb.createSheet(LEGEND);
            Row lh = l.createRow(0);
            String[] legendHead = {"Code", "Bezeichnung", "Zeiten", "Bezahlte Stunden"};
            for (int i = 0; i < legendHead.length; i++) {
                cell(lh, i, legendHead[i], st.header);
            }
            int lr = 1;
            for (PlanSheet.LegendLine line : plan.legend()) {
                Row row = l.createRow(lr++);
                cell(row, 0, line.code(), st.cell);
                cell(row, 1, line.label(), st.cell);
                cell(row, 2, line.times(), st.cell);
                cell(row, 3, line.hours(), st.cell);
            }
            l.setColumnWidth(0, 10 * 256);
            l.setColumnWidth(1, 36 * 256);
            l.setColumnWidth(2, 24 * 256);
            l.setColumnWidth(3, 16 * 256);

            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void text(Sheet s, int r, int c, String value, CellStyle style) {
        Row row = s.getRow(r) == null ? s.createRow(r) : s.getRow(r);
        cell(row, c, value, style);
    }

    private static void cell(Row row, int c, String value, CellStyle style) {
        Cell cell = row.createCell(c);
        cell.setCellValue(value);
        if (style != null) {
            cell.setCellStyle(style);
        }
    }

    private static void number(Row row, int c, BigDecimal value, CellStyle style) {
        Cell cell = row.createCell(c);
        if (value != null) {
            cell.setCellValue(value.doubleValue());
        }
        cell.setCellStyle(style);
    }

    private static final class Styles {
        final CellStyle title;
        final CellStyle header;
        final CellStyle headerWeekend;
        final CellStyle cell;
        final CellStyle centered;
        final CellStyle weekend;
        final CellStyle outside;
        final CellStyle number;

        Styles(Workbook wb) {
            Font big = wb.createFont();
            big.setBold(true);
            big.setFontHeightInPoints((short) 14);
            title = wb.createCellStyle();
            title.setFont(big);
            Font bold = wb.createFont();
            bold.setBold(true);
            header = bordered(wb);
            header.setFont(bold);
            header.setAlignment(HorizontalAlignment.CENTER);
            headerWeekend = bordered(wb);
            headerWeekend.cloneStyleFrom(header);
            fill(headerWeekend, IndexedColors.GREY_25_PERCENT);
            cell = bordered(wb);
            centered = bordered(wb);
            centered.setAlignment(HorizontalAlignment.CENTER);
            weekend = bordered(wb);
            weekend.cloneStyleFrom(centered);
            fill(weekend, IndexedColors.GREY_25_PERCENT);
            outside = bordered(wb);
            outside.cloneStyleFrom(centered);
            fill(outside, IndexedColors.GREY_50_PERCENT);
            number = bordered(wb);
            number.setDataFormat(wb.createDataFormat().getFormat("0.00"));
        }

        private static CellStyle bordered(Workbook wb) {
            CellStyle s = wb.createCellStyle();
            s.setBorderTop(BorderStyle.THIN);
            s.setBorderBottom(BorderStyle.THIN);
            s.setBorderLeft(BorderStyle.THIN);
            s.setBorderRight(BorderStyle.THIN);
            return s;
        }

        private static void fill(CellStyle s, IndexedColors colour) {
            s.setFillForegroundColor(colour.getIndex());
            s.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        }
    }
}
