package de.dienstplan.importer;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import org.apache.poi.hssf.util.HSSFColor;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Color;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFColor;

/**
 * One sheet as plain cells, so detecting and reading the layout need no Excel library (and tests can build grids
 * by hand). Text is what Excel shows (German format); numeric cells also keep their number, date cells their date.
 * Rows and columns are 0-based, as in POI; {@link #ref} gives the cell name Excel shows ("C6").
 */
public final class SheetGrid {

    /**
     * One cell.
     *
     * @param number the value of a numeric cell (also a formula's cached number), else null
     * @param fill   the cell's solid fill colour as "RRGGBB" (upper case), or null for none or white
     */
    record GridCell(String text, Double number, LocalDate date, String fill) {

        static final GridCell EMPTY = new GridCell("", null, null, null);

        GridCell(String text, Double number, LocalDate date) {
            this(text, number, date, null);
        }
    }

    private final String name;
    private final List<List<GridCell>> rows;

    SheetGrid(String name, List<List<GridCell>> rows) {
        this.name = name;
        this.rows = rows;
    }

    /** Every sheet of the workbook, in order. */
    static List<SheetGrid> of(Workbook workbook) {
        DataFormatter formatter = new DataFormatter(Locale.GERMANY);
        // a formula cell shows its last calculated value, as in Excel (else POI gives the formula text "SUM(D4:AE4)")
        formatter.setUseCachedValuesForFormulaCells(true);
        List<SheetGrid> sheets = new ArrayList<>();
        for (Sheet sheet : workbook) {
            sheets.add(of(sheet, formatter));
        }
        return sheets;
    }

    private static SheetGrid of(Sheet sheet, DataFormatter formatter) {
        List<List<GridCell>> rows = new ArrayList<>();
        for (int r = 0; r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            List<GridCell> cells = new ArrayList<>();
            if (row != null) {
                for (int c = 0; c < Math.max(0, row.getLastCellNum()); c++) {
                    cells.add(cell(row.getCell(c), formatter));
                }
            }
            rows.add(cells);
        }
        return new SheetGrid(sheet.getSheetName(), rows);
    }

    private static GridCell cell(Cell cell, DataFormatter formatter) {
        if (cell == null) {
            return GridCell.EMPTY;
        }
        String text = formatter.formatCellValue(cell).strip();
        String fill = fill(cell.getCellStyle());
        boolean numeric = cell.getCellType() == CellType.NUMERIC
                || cell.getCellType() == CellType.FORMULA && cell.getCachedFormulaResultType() == CellType.NUMERIC;
        if (!numeric) {
            return new GridCell(text, null, null, fill);
        }
        double value = cell.getNumericCellValue();
        LocalDate date = DateUtil.isCellDateFormatted(cell) ? cell.getLocalDateTimeCellValue().toLocalDate() : null;
        return new GridCell(text, value, date, fill);
    }

    /** Solid fill as "RRGGBB" (.xlsx with theme tint applied, .xls from the palette); null for none or white. */
    static String fill(CellStyle style) {
        if (style == null || style.getFillPattern() != FillPatternType.SOLID_FOREGROUND) {
            return null;
        }
        byte[] rgb = null;
        Color color = style.getFillForegroundColorColor();
        if (color instanceof XSSFColor x) {
            rgb = x.getRGBWithTint();
        } else if (color instanceof HSSFColor h && h.getIndex() != HSSFColor.HSSFColorPredefined.AUTOMATIC.getIndex()) {
            short[] t = h.getTriplet();
            rgb = new byte[] {(byte) t[0], (byte) t[1], (byte) t[2]};
        }
        if (rgb == null || rgb.length < 3) {
            return null;
        }
        String hex = "%02X%02X%02X".formatted(rgb[rgb.length - 3] & 0xFF, rgb[rgb.length - 2] & 0xFF, rgb[rgb.length - 1] & 0xFF);
        return "FFFFFF".equals(hex) ? null : hex;
    }

    String name() {
        return name;
    }

    /** Index of the last row (-1 = empty sheet), like POI's getLastRowNum. */
    int lastRow() {
        return rows.size() - 1;
    }

    /** Number of cells in the row (0 for an empty or missing row). */
    int width(int r) {
        return r < 0 || r >= rows.size() ? 0 : rows.get(r).size();
    }

    GridCell cell(int r, int c) {
        if (r < 0 || r >= rows.size() || c < 0) {
            return GridCell.EMPTY;
        }
        List<GridCell> row = rows.get(r);
        return c < row.size() ? row.get(c) : GridCell.EMPTY;
    }

    /** The text Excel shows, stripped; "" for an empty or missing cell. */
    String text(int r, int c) {
        return cell(r, c).text();
    }

    boolean hasAnyValue(int r) {
        return r >= 0 && r < rows.size() && rows.get(r).stream().anyMatch(cell -> !cell.text().isEmpty());
    }

    /** The cells of a row, for scanning. */
    List<GridCell> row(int r) {
        return r < 0 || r >= rows.size() ? List.of() : Collections.unmodifiableList(rows.get(r));
    }

    static String ref(int r, int c) {
        return new CellReference(r, c).formatAsString(false);
    }
}
