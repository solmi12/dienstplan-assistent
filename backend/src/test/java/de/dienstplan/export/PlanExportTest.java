package de.dienstplan.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;

import de.dienstplan.schedules.ScheduleDtos.Balance;
import de.dienstplan.schedules.ScheduleDtos.Entry;
import de.dienstplan.schedules.ScheduleDtos.MonthPlan;
import de.dienstplan.schedules.ScheduleDtos.PersonPlan;

/** February 2027 (28 days, 1st = Monday). People and balances are TEST VALUES; F6 / UR as in the legend. */
class PlanExportTest {

    static final YearMonth FEBRUARY = YearMonth.of(2027, 2);
    static final LocalDateTime MADE = LocalDateTime.of(2027, 1, 20, 9, 30);

    private static Entry f6(LocalDate day) {
        return new Entry(UUID.randomUUID(), day, UUID.randomUUID(), "F6", "Frühdienst", "FRUEH", "06:15", "13:45",
                null, null, "7.00", "AB", false, false);
    }

    private static Entry ur(LocalDate day) {
        return new Entry(UUID.randomUUID(), day, UUID.randomUUID(), "UR", "Urlaub (GW)", "ABWESEND", "08:00", "08:00",
                null, null, null, null, true, false);
    }

    private static MonthPlan plan() {
        List<LocalDate> days = FEBRUARY.atDay(1).datesUntil(FEBRUARY.atEndOfMonth().plusDays(1)).toList();
        PersonPlan anna = new PersonPlan(UUID.randomUUID(), "Test, Anna", "FACHKRAFT", "AB", true, LocalDate.of(2020, 1, 1),
                null, new Balance(new BigDecimal("140.00"), new BigDecimal("3.50"), new BigDecimal("14.00"), new BigDecimal("-122.50")),
                List.of(f6(days.get(0)), ur(days.get(1)), f6(days.get(5))));
        // Bruno leaves on 14.02.: days after are outside; no group, no balance
        PersonPlan bruno = new PersonPlan(UUID.randomUUID(), "Test, Bruno", null, null, true, LocalDate.of(2020, 1, 1),
                LocalDate.of(2027, 2, 14), null, List.of(f6(days.get(2))));
        return new MonthPlan(UUID.randomUUID(), "2027-02", "CHOSEN", days, List.of(anna, bruno));
    }

    @Test
    void theSheetShowsWhatThePlanPageShows() {
        PlanSheet sheet = PlanSheet.of(plan(), null, "Haus Test", MADE);

        assertThat(sheet.title()).isEqualTo("Dienstplan Februar 2027");
        assertThat(sheet.subtitle()).isEqualTo("Haus Test · erstellt am 20.01.2027 09:30");
        PlanSheet.Row anna = sheet.rows().get(0);
        assertThat(anna.group()).isEqualTo("Fachkraft");
        assertThat(anna.cells().subList(0, 7)).containsExactly("F6", "UR", "", "", "", "F6", "");
        assertThat(anna.ist()).isEqualByComparingTo("14.00"); // as stored
        PlanSheet.Row bruno = sheet.rows().get(1);
        assertThat(bruno.group()).isEqualTo("Gruppe fehlt");
        assertThat(bruno.outside().get(13)).isFalse();
        assertThat(bruno.outside().get(14)).isTrue();
        assertThat(bruno.soll()).isNull();
        assertThat(sheet.legend()).containsExactly(
                new PlanSheet.LegendLine("F6", "Frühdienst", "06:15–13:45", "7,00"),
                new PlanSheet.LegendLine("UR", "Urlaub (GW)", "08:00–08:00", ""));
    }

    @Test
    void aStationSheetHasOnlyThePeopleOfThatStation() {
        MonthPlan all = plan();
        LocalDate day = all.days().get(3);
        Entry nb = new Entry(UUID.randomUUID(), day, UUID.randomUUID(), "S8", "Spätdienst", "SPAET", "13:00", "21:00",
                null, null, "7.50", "NB", false, false);
        // Clara: home station NB, works only on NB
        PersonPlan clara = new PersonPlan(UUID.randomUUID(), "Test, Clara", "HELFER", "NB", true, LocalDate.of(2020, 1, 1),
                null, null, List.of(nb));
        MonthPlan plan = new MonthPlan(all.scheduleId(), all.month(), all.status(), all.days(),
                List.of(all.people().get(0), all.people().get(1), clara));

        PlanSheet ab = PlanSheet.of(plan, null, new PlanSheet.Station("AB", "Altbau"), "Haus Test", MADE);
        assertThat(ab.title()).isEqualTo("Dienstplan Februar 2027 – Station Altbau (AB)");
        // Anna: home station AB; Bruno: no home station but an entry on AB
        assertThat(ab.rows()).extracting(PlanSheet.Row::name).containsExactly("Test, Anna", "Test, Bruno");
        assertThat(ab.legend()).extracting(PlanSheet.LegendLine::code).containsExactly("F6", "UR");

        PlanSheet nbSheet = PlanSheet.of(plan, 1, new PlanSheet.Station("nb", "Neubau"), null, MADE);
        assertThat(nbSheet.title()).isEqualTo("Dienstplan Februar 2027 – Station Neubau (nb) – Vorschlag 1");
        assertThat(nbSheet.rows()).extracting(PlanSheet.Row::name).containsExactly("Test, Clara");
        assertThat(nbSheet.legend()).extracting(PlanSheet.LegendLine::code).containsExactly("S8");
    }

    @Test
    void aSuggestionShowsItsOwnIstAndSaldo() {
        PlanSheet sheet = PlanSheet.of(plan(), 2, null, MADE);

        assertThat(sheet.title()).isEqualTo("Dienstplan Februar 2027 – Vorschlag 2");
        assertThat(sheet.subtitle()).isEqualTo("erstellt am 20.01.2027 09:30");
        PlanSheet.Row anna = sheet.rows().get(0);
        // Ist = 2 × F6 = 14,00; Saldo = Saldo VM + Ist - Soll = 3,50 + 14,00 - 140,00
        assertThat(anna.ist()).isEqualByComparingTo("14.00");
        assertThat(anna.saldo()).isEqualByComparingTo("-122.50");
        // no Soll known: no Saldo
        assertThat(sheet.rows().get(1).ist()).isEqualByComparingTo("7.00");
        assertThat(sheet.rows().get(1).saldo()).isNull();
    }

    @Test
    void excelHasThePlanAndTheLegend() throws IOException {
        byte[] file = ExcelWriter.write(PlanSheet.of(plan(), null, "Haus Test", MADE));

        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(file))) {
            DataFormatter text = new DataFormatter(java.util.Locale.GERMANY);
            Sheet s = wb.getSheet(ExcelWriter.SHEET);
            assertThat(s.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Dienstplan Februar 2027");
            assertThat(text.formatCellValue(s.getRow(3).getCell(ExcelWriter.FIRST_DAY))).isEqualTo("1");
            assertThat(s.getRow(4).getCell(ExcelWriter.FIRST_DAY).getStringCellValue()).isEqualTo("Mo");
            assertThat(s.getRow(4).getCell(ExcelWriter.FIRST_DAY + 5).getStringCellValue()).isEqualTo("Sa");
            var anna = s.getRow(ExcelWriter.FIRST_PERSON);
            assertThat(anna.getCell(0).getStringCellValue()).isEqualTo("Test, Anna");
            assertThat(anna.getCell(2).getStringCellValue()).isEqualTo("AB");
            assertThat(anna.getCell(ExcelWriter.FIRST_DAY).getStringCellValue()).isEqualTo("F6");
            assertThat(anna.getCell(ExcelWriter.FIRST_DAY + 1).getStringCellValue()).isEqualTo("UR");
            int balance = ExcelWriter.FIRST_DAY + 28;
            assertThat(s.getRow(3).getCell(balance).getStringCellValue()).isEqualTo("Soll");
            assertThat(anna.getCell(balance).getNumericCellValue()).isEqualTo(140.0);
            assertThat(anna.getCell(balance + 3).getNumericCellValue()).isEqualTo(-122.5);
            assertThat(s.getRow(ExcelWriter.FIRST_PERSON + 1).getCell(1).getStringCellValue()).isEqualTo("Gruppe fehlt");
            assertThat(s.getLastRowNum()).isEqualTo(ExcelWriter.FIRST_PERSON + 1);

            Sheet legend = wb.getSheet(ExcelWriter.LEGEND);
            assertThat(legend.getRow(1).getCell(0).getStringCellValue()).isEqualTo("F6");
            assertThat(legend.getRow(1).getCell(3).getStringCellValue()).isEqualTo("7,00");
            assertThat(legend.getRow(2).getCell(0).getStringCellValue()).isEqualTo("UR");
        }
    }

    @Test
    void pdfIsALandscapePageWithThePlanAndTheLegend() throws IOException {
        byte[] file = PdfWriter.write(PlanSheet.of(plan(), 1, "Haus Test", MADE));

        assertThat(new String(file, 0, 5, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        try (PdfReader reader = new PdfReader(file)) {
            assertThat(reader.getNumberOfPages()).isEqualTo(1);
            var size = reader.getPageSizeWithRotation(1);
            assertThat(size.getWidth()).isGreaterThan(size.getHeight());
            String text = new PdfTextExtractor(reader).getTextFromPage(1);
            assertThat(text).contains("Dienstplan Februar 2027 – Vorschlag 1", "Haus Test", "Test, Anna", "Test, Bruno",
                    "Gruppe fehlt", "Legende", "Frühdienst", "06:15–13:45", "-122,50");
        }
    }
}
