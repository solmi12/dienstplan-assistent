package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.time.YearMonth;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

/** Step C: when the app cannot read a file itself, the layouts the PDL showed for earlier files are tried. */
class SavedLayoutReadingTest {

    private final StandardLayoutReader reader = new StandardLayoutReader();

    private static LayoutDto layout(String json) {
        return JsonMapper.builder().build().readValue(json, LayoutDto.class);
    }

    private static final LayoutDto FITS = layout(ImportPreviewApiTest.ONE_ROW_LAYOUT);
    /** names in column A: "1", "2" are no names, the days are not under row 2 */
    private static final LayoutDto WRONG = layout("""
            {"dayHeaderRow": 2, "firstDayColumn": "D", "nameColumn": "A", "firstPersonRow": 4, "rowsPerPerson": 1,
             "contract": {"column": "C", "row": 1}}""");

    private StandardLayoutReader.Reading read(byte[] file, YearMonth month, List<LayoutDto> saved) {
        return reader.read(new ByteArrayInputStream(file), month, null, saved);
    }

    @Test
    void theFirstSavedLayoutThatReadsTheFileWithoutErrorsIsUsed() {
        StandardLayoutReader.Reading reading = read(ImportPreviewApiTest.oneRowPlan(), null, List.of(WRONG, FITS, FITS));

        assertThat(reading.savedIndex()).isEqualTo(1);
        assertThat(reading.month().hasErrors()).isFalse();
        assertThat(reading.month().month()).isEqualTo(YearMonth.of(2027, 2));
        assertThat(reading.month().people()).extracting(ImportedMonth.Person::name)
                .containsExactly("Müller, Anna", "Erfunden, Erika");
        assertThat(reading.layout().sheet()).isEqualTo("Plan");
    }

    @Test
    void noSavedLayoutFitsThenTheAppsOwnFailureStays() {
        StandardLayoutReader.Reading reading = read(ImportPreviewApiTest.oneRowPlan(), null, List.of(WRONG));

        assertThat(reading.savedIndex()).isEqualTo(-1);
        assertThat(reading.layout()).isNull();
        assertThat(reading.month().problems()).extracting(ImportedMonth.Problem::message)
                .containsExactly("Kopfzeile mit den Tagen 1, 2, 3, … nicht gefunden");
    }

    @Test
    void aSavedSheetNameTheFileDoesNotHaveFallsBackToTheSheetTheAppPicks() {
        LayoutDto otherSheet = layout(ImportPreviewApiTest.ONE_ROW_LAYOUT.replace("{", "{\"sheet\": \"Plan Januar\", "));

        StandardLayoutReader.Reading reading = read(ImportPreviewApiTest.oneRowPlan(), null, List.of(otherSheet));

        assertThat(reading.savedIndex()).isZero();
        assertThat(reading.layout().sheet()).isEqualTo("Plan");
    }

    @Test
    void aFileTheAppReadsItselfIgnoresTheSavedLayouts() {
        StandardLayoutReader.Reading reading = read(ImportPreviewApiTest.februaryPlan(), null, List.of(FITS));

        assertThat(reading.savedIndex()).isEqualTo(-1);
        assertThat(reading.layout().nameColumn()).isZero();
    }

    /** {@link ImportPreviewApiTest#oneRowPlan()} without "Dienstplan Februar 2027" in A1. */
    private static byte[] withoutMonth() throws Exception {
        try (var wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new ByteArrayInputStream(ImportPreviewApiTest.oneRowPlan()));
             var out = new java.io.ByteArrayOutputStream()) {
            wb.getSheet("Plan").getRow(0).getCell(0).setCellValue("Dienstplan");
            wb.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void withoutAMonthTheMonthIsAskedFirstThenTheSavedLayoutReadsIt() throws Exception {
        StandardLayoutReader.Reading noMonth = read(withoutMonth(), null, List.of(FITS));
        assertThat(noMonth.savedIndex()).isEqualTo(-1);
        assertThat(noMonth.month().problems()).extracting(ImportedMonth.Problem::message)
                .containsExactly(StandardLayoutReader.MONTH_NOT_FOUND);

        StandardLayoutReader.Reading given = read(withoutMonth(), YearMonth.of(2027, 2), List.of(FITS));
        assertThat(given.savedIndex()).isZero();
        assertThat(given.month().month()).isEqualTo(YearMonth.of(2027, 2));
    }

    @Test
    void defaultNameComesFromTheFile() {
        assertThat(ImportLayoutStore.defaultName("C:\\Users\\pdl\\Dienstplan Januar.xlsx", java.time.LocalDate.of(2026, 12, 3)))
                .isEqualTo("Aufbau aus Dienstplan Januar.xlsx");
        assertThat(ImportLayoutStore.defaultName(" ", java.time.LocalDate.of(2026, 12, 3)))
                .isEqualTo("Aufbau vom 03.12.2026");
        assertThat(ImportLayoutStore.defaultName("x".repeat(300), java.time.LocalDate.of(2026, 12, 3)))
                .hasSize(ImportLayoutStore.MAX_NAME);
    }
}
