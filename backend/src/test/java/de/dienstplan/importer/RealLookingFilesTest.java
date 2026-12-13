package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.function.Consumer;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import de.dienstplan.importer.ImportedMonth.Person;
import de.dienstplan.importer.ImportedMonth.Problem;

/**
 * Plans as homes make them by hand or with other programs (import of any layout, "many real-looking test files"):
 * each test builds one kind of file with POI and reads it like the preview does, with the layout the PDL would show
 * in the dialog. Invented names only; codes and contracts are examples, not real data.
 */
class RealLookingFilesTest {

    private static final YearMonth FEBRUARY = YearMonth.of(2027, 2);
    private final StandardLayoutReader reader = new StandardLayoutReader();

    /** Nr | Name | Vertrag | 1..28, one row per person, as the dialog sends it after clicking day 1 and two names. */
    private static LayoutDto oneRow(int dayHeaderRow, int firstPersonRow, Integer lastPersonRow) {
        return new LayoutDto(null, dayHeaderRow, "D", null, "B", firstPersonRow, lastPersonRow, 1, null,
                new LayoutDto.FieldDto("C", 1), null, null, null, null);
    }

    @Test
    void sollAndCodesWrittenAsFormulasAreReadAsTheirValues() throws IOException {
        byte[] file = workbook(wb -> {
            Sheet s = wb.createSheet("Plan");
            text(s, 0, 0, "Dienstplan Februar 2027");
            header(s, 2, "Soll");
            person(s, 3, 1, "Testperson, Alma", "38,50 Std./Woche", "F6", "S1");
            // Soll = 2 × 77,25 and the code of day 2 picked by a formula, as in hand-made plans
            s.getRow(3).createCell(31).setCellFormula("2*77.25");
            s.getRow(3).createCell(4).setCellFormula("IF(1=1,\"S1\",\"\")");
            wb.getCreationHelper().createFormulaEvaluator().evaluateAll();
        });
        LayoutDto layout = new LayoutDto(null, 3, "D", null, "B", 4, null, 1, null, new LayoutDto.FieldDto("C", 1),
                new LayoutDto.FieldDto("AF", 1), null, null, null);

        ImportedMonth month = reader.read(new ByteArrayInputStream(file), null, layout).month();

        assertThat(errors(month)).isEmpty();
        assertThat(month.people()).singleElement().satisfies(p -> {
            assertThat(p.soll()).isEqualByComparingTo("154.5");
            assertThat(p.days().get(1).code()).isEqualTo("S1");
        });
    }

    @Test
    void theMonthMayStandOnlyInTheSheetName() throws IOException {
        byte[] file = workbook(wb -> {
            Sheet s = wb.createSheet("Februar 2027");
            header(s, 0, null);
            person(s, 1, 1, "Testperson, Alma", "38,50 Std./Woche", "F6");
        });

        ImportedMonth month = reader.read(new ByteArrayInputStream(file), null, oneRow(1, 2, null)).month();

        assertThat(month.month()).isEqualTo(FEBRUARY);
        assertThat(month.people()).extracting(Person::name).containsExactly("Testperson, Alma");
    }

    @Test
    void theMonthMayComeOnlyFromTheDatesOfTheDayHeader() throws IOException {
        byte[] file = workbook(wb -> {
            Sheet s = wb.createSheet("Tabelle1");
            Row header = s.createRow(0);
            header.createCell(1).setCellValue("Name");
            CellStyle dates = wb.createCellStyle();
            dates.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("dd.mm."));
            for (int d = 1; d <= 28; d++) {
                Cell c = header.createCell(2 + d);
                c.setCellValue(FEBRUARY.atDay(d));
                c.setCellStyle(dates);
            }
            person(s, 1, 1, "Testperson, Alma", "38,50 Std./Woche", "F6");
        });

        ImportedMonth month = reader.read(new ByteArrayInputStream(file), null, oneRow(1, 2, null)).month();

        assertThat(month.month()).isEqualTo(FEBRUARY);
        assertThat(month.people()).hasSize(1);
    }

    @Test
    void twoRowsPerPersonWithTheStationBelowTheCode() throws IOException {
        byte[] file = workbook(wb -> {
            Sheet s = wb.createSheet("Plan");
            text(s, 0, 0, "Februar 2027");
            header(s, 1, null);
            person(s, 2, 1, "Testperson, Alma", "38,50 Std./Woche", "F6", "S1");
            row(s, 3, "", "", "", "AB", "NB");
            person(s, 4, 2, "Testperson, Bruno", "20,00 Std./Woche", "", "N");
            row(s, 5, "", "", "", "", "AB");
        });
        LayoutDto layout = new LayoutDto(null, 2, "D", null, "B", 3, null, 2, null, new LayoutDto.FieldDto("C", 1),
                null, null, null, null);

        ImportedMonth month = reader.read(new ByteArrayInputStream(file), null, layout).month();

        assertThat(errors(month)).isEmpty();
        assertThat(month.people()).extracting(Person::name).containsExactly("Testperson, Alma", "Testperson, Bruno");
        assertThat(month.people().get(0).days().get(1).marks()).containsExactly("NB");
        assertThat(month.people().get(1).days().get(1).code()).isEqualTo("N");
        assertThat(month.people().get(1).days().get(1).marks()).containsExactly("AB");
    }

    /**
     * People grouped by station with a heading line between them ("Wohnbereich B"). Without "letzte Zeile" the
     * heading must not end the list silently: the people below are read and the heading is reported (also the one
     * above the first person). A line after the last person (signature) still ends the list.
     */
    @Test
    void aHeadingLineBetweenGroupsDoesNotLoseThePeopleBelowIt() throws IOException {
        byte[] file = workbook(wb -> {
            Sheet s = wb.createSheet("Plan");
            text(s, 0, 0, "Dienstplan Februar 2027");
            header(s, 1, null);
            row(s, 2, "", "Wohnbereich A");
            person(s, 3, 1, "Testperson, Alma", "38,50 Std./Woche", "F6");
            row(s, 4, "", "Wohnbereich B");
            person(s, 5, 2, "Testperson, Bruno", "20,00 Std./Woche", "N");
            row(s, 7, "", "Unterschrift PDL:");
        });

        ImportedMonth month = reader.read(new ByteArrayInputStream(file), null, oneRow(2, 3, null)).month();

        assertThat(errors(month)).isEmpty();
        assertThat(month.people()).extracting(Person::name).containsExactly("Testperson, Alma", "Testperson, Bruno");
        assertThat(month.problems()).extracting(Problem::message)
                .doesNotContain("Zeile 8 „Unterschrift PDL:“ übersprungen: keine Dienste eingetragen")
                .contains("Zeile 3 „Wohnbereich A“ übersprungen: keine Dienste eingetragen",
                        "Zeile 5 „Wohnbereich B“ übersprungen: keine Dienste eingetragen");
    }

    @Test
    void longOrShortWeekdayNamesAndAHolidayMarkAreUnderstood() throws IOException {
        byte[] file = workbook(wb -> {
            Sheet s = wb.createSheet("Plan");
            text(s, 0, 0, "Februar 2027");
            header(s, 1, null);
            Row weekdays = s.createRow(2);
            String[] names = {"Montag", "Di.", "MI", "Do", "Fe", "Sa", "So"}; // 1.2.2027 is a Monday
            for (int d = 1; d <= 28; d++) {
                weekdays.createCell(2 + d).setCellValue(names[(d - 1) % 7]);
            }
            person(s, 3, 1, "Testperson, Alma", "38,50 Std./Woche", "F6");
        });
        LayoutDto layout = new LayoutDto(null, 2, "D", 3, "B", 4, null, 1, null, new LayoutDto.FieldDto("C", 1),
                null, null, null, null);

        ImportedMonth month = reader.read(new ByteArrayInputStream(file), null, layout).month();

        assertThat(errors(month)).isEmpty();
        assertThat(month.holidays()).contains(LocalDate.of(2027, 2, 5));
    }

    @Test
    void aMergedNameCellOverTheTwoRowsOfAPersonIsOnePerson() throws IOException {
        byte[] file = workbook(wb -> {
            Sheet s = wb.createSheet("Plan");
            text(s, 0, 0, "Februar 2027");
            header(s, 1, null);
            person(s, 2, 1, "Testperson, Alma", "38,50 Std./Woche", "F6");
            row(s, 3, "", "", "", "AB");
            s.addMergedRegion(new org.apache.poi.ss.util.CellRangeAddress(2, 3, 1, 1));
        });
        LayoutDto layout = new LayoutDto(null, 2, "D", null, "B", 3, null, 2, null, new LayoutDto.FieldDto("C", 1),
                null, null, null, null);

        ImportedMonth month = reader.read(new ByteArrayInputStream(file), null, layout).month();

        assertThat(errors(month)).isEmpty();
        assertThat(month.people()).singleElement().satisfies(p -> assertThat(p.days().get(0).marks()).containsExactly("AB"));
    }

    /** Nachname | Vorname in two columns: read as "Nachname, Vorname", the way the standard layout writes names. */
    @Test
    void firstAndLastNameInTwoColumns() throws IOException {
        byte[] file = workbook(wb -> {
            Sheet s = wb.createSheet("Plan");
            text(s, 0, 0, "Februar 2027");
            row(s, 1, "Nachname", "Vorname", "Vertrag");
            for (int d = 1; d <= 28; d++) {
                s.getRow(1).createCell(2 + d).setCellValue(d);
            }
            person(s, 2, 0, "Testperson", "38,50 Std./Woche", "F6");
            s.getRow(2).getCell(0).setCellValue("Testperson");
            s.getRow(2).getCell(1).setCellValue("Alma");
            s.getRow(2).getCell(2).setCellValue("38,50 Std./Woche");
            row(s, 3, "Beispiel", "", "20,00 Std./Woche", "", "N");
        });
        LayoutDto layout = new LayoutDto(null, 2, "D", null, "A", 3, null, 1, null, new LayoutDto.FieldDto("C", 1),
                null, null, null, null, "B");

        ImportedMonth month = reader.read(new ByteArrayInputStream(file), null, layout).month();

        assertThat(errors(month)).isEmpty();
        assertThat(month.people()).extracting(Person::name).containsExactly("Testperson, Alma", "Beispiel");
    }

    /** Older homes save Excel 97-2003 (.xls): read the same way, colours from the palette. */
    @Test
    void anOldXlsFileIsReadToo() throws IOException {
        byte[] file;
        try (org.apache.poi.hssf.usermodel.HSSFWorkbook wb = new org.apache.poi.hssf.usermodel.HSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet s = wb.createSheet("Plan");
            text(s, 0, 0, "Dienstplan Februar 2027");
            header(s, 1, null);
            person(s, 2, 1, "Testperson, Alma", "38,50 Std./Woche", "F6");
            CellStyle orange = wb.createCellStyle();
            orange.setFillForegroundColor(org.apache.poi.ss.usermodel.IndexedColors.LIGHT_ORANGE.getIndex());
            orange.setFillPattern(org.apache.poi.ss.usermodel.FillPatternType.SOLID_FOREGROUND);
            s.getRow(2).createCell(4).setCellStyle(orange);
            wb.write(out);
            file = out.toByteArray();
        }

        ImportedMonth month = reader.read(new ByteArrayInputStream(file), null, oneRow(2, 3, null)).month();

        assertThat(errors(month)).isEmpty();
        assertThat(month.people()).singleElement().satisfies(p -> {
            assertThat(p.contractText()).isEqualTo("38,50 Std./Woche");
            assertThat(p.days().get(0).code()).isEqualTo("F6");
            assertThat(p.days().get(1).colour()).isEqualTo("FF9900");
        });
    }

    // ---- building the files ----

    private static List<Problem> errors(ImportedMonth month) {
        return month.problems().stream().filter(p -> p.level() == Problem.Level.ERROR).toList();
    }

    private static byte[] workbook(Consumer<Workbook> content) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            content.accept(wb);
            wb.write(out);
            return out.toByteArray();
        }
    }

    /** Nr | Name | Vertrag | 1 … 28 (columns D..AE), optionally one more heading after the days (column AF). */
    private static void header(Sheet s, int r, String after) {
        Row row = s.createRow(r);
        row.createCell(0).setCellValue("Nr");
        row.createCell(1).setCellValue("Name");
        row.createCell(2).setCellValue("Vertrag");
        for (int d = 1; d <= 28; d++) {
            row.createCell(2 + d).setCellValue(d);
        }
        if (after != null) {
            row.createCell(31).setCellValue(after);
        }
    }

    private static void person(Sheet s, int r, int nr, String name, String contract, String... codes) {
        Row row = s.createRow(r);
        row.createCell(0).setCellValue(nr);
        row.createCell(1).setCellValue(name);
        row.createCell(2).setCellValue(contract);
        for (int i = 0; i < codes.length; i++) {
            if (!codes[i].isEmpty()) {
                row.createCell(3 + i).setCellValue(codes[i]);
            }
        }
    }

    private static void row(Sheet s, int r, String... texts) {
        Row row = s.getRow(r) == null ? s.createRow(r) : s.getRow(r);
        for (int c = 0; c < texts.length; c++) {
            if (!texts[c].isEmpty()) {
                row.createCell(c).setCellValue(texts[c]);
            }
        }
    }

    private static void text(Sheet s, int r, int c, String text) {
        row(s, r, java.util.stream.Stream.concat(java.util.stream.Stream.generate(() -> "").limit(c),
                java.util.stream.Stream.of(text)).toArray(String[]::new));
    }
}
