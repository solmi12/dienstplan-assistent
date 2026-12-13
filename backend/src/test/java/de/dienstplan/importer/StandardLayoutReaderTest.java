package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import de.dienstplan.importer.ImportedMonth.Contract;
import de.dienstplan.importer.ImportedMonth.Day;
import de.dienstplan.importer.ImportedMonth.Person;
import de.dienstplan.importer.ImportedMonth.Problem;

/** All names are invented. */
class StandardLayoutReaderTest {

    /** Test file built like the standard layout print (git-ignored: it holds a legend extract). */
    private static final Path TEST_FILE = Path.of("..", "docs", "test-dienstplan-2026-12.xlsx");

    private final StandardLayoutReader reader = new StandardLayoutReader();

    // ---- the test file in docs/ ----

    private ImportedMonth testFile() throws IOException {
        assumeTrue(Files.exists(TEST_FILE), "docs/test-dienstplan-2026-12.xlsx not present (git-ignored)");
        try (InputStream in = Files.newInputStream(TEST_FILE)) {
            return reader.read(in);
        }
    }

    @Test
    void testFileIsReadCompletely() throws IOException {
        ImportedMonth month = testFile();

        assertThat(month.problems()).isEmpty();
        assertThat(month.month()).isEqualTo(YearMonth.of(2026, 12));
        assertThat(month.holidays()).containsExactly(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 26));
        assertThat(month.people()).hasSize(20);
        assertThat(month.people()).allSatisfy(p -> assertThat(p.days()).hasSize(31));
    }

    @Test
    void personBlockAsWritten() throws IOException {
        Person first = testFile().people().getFirst();

        assertThat(first.name()).isEqualTo("Mustermann, Petra");
        assertThat(first.title()).isEqualTo("PDL");
        assertThat(first.contractText()).isEqualTo("38.50 Std./Woche");
        assertThat(first.contract()).isEqualTo(new Contract(new BigDecimal("38.5"), Contract.Period.WOCHE));
        assertThat(first.soll()).isEqualByComparingTo("169.4");
        assertThat(first.saldoVm()).isEqualByComparingTo("43.13");
        assertThat(first.ist()).isEqualByComparingTo("180");
        assertThat(first.saldo()).isEqualByComparingTo("53.73");
        assertThat(first.row()).isEqualTo(6);
        assertThat(first.days().getFirst()).isEqualTo(new Day(LocalDate.of(2026, 12, 1), "A3", List.of(), "C6"));
    }

    @Test
    void stationAndMarksComeFromTheRowsBelow() throws IOException {
        List<Person> people = testFile().people();
        Person thomas = byName(people, "Beispiel, Thomas");
        Person michael = byName(people, "Probst, Michael");

        assertThat(thomas.days().get(1)).isEqualTo(new Day(LocalDate.of(2026, 12, 2), "F6", List.of("NB"), "D9"));
        assertThat(thomas.days().get(0).marks()).isEmpty();
        assertThat(michael.days().get(1).marks()).containsExactly("FW");
        assertThat(michael.days().get(2).marks()).containsExactly("NB");
    }

    @Test
    void everyTitleAndContractOfTheTestFile() throws IOException {
        List<Person> people = testFile().people();

        assertThat(people).extracting(Person::title).containsOnly("PDL", "WBL", "Pflegefachkraft",
                "Pflegehilfskraft", "Azubi");
        assertThat(byName(people, "Muster, Elke").contract())
                .isEqualTo(new Contract(new BigDecimal("27"), Contract.Period.WOCHE));
        assertThat(byName(people, "Nummer, Ayşe").days().get(15).code()).isEqualTo("UR");
        assertThat(byName(people, "Azubi, Emma").days().getFirst().code()).isEqualTo("ABS");
    }

    // ---- small workbooks built here ----

    @Test
    void germanNumbersYearlyContractAndCodeWithMarkInOneCell() {
        ImportedMonth month = read(plan("Gesamtplanung Pflege Februar 2027", "Mo", wb -> {
            person(wb, 5, "Erfunden, Erika", "8,00", "-30,80", "104,00 Std./Jahr", "Krankenschwester/Krankenpfleger",
                    "0", "-38,80");
            wb.getRow(5).createCell(2).setCellValue("F6 AB");
        }));

        assertThat(month.problems()).isEmpty();
        Person erika = month.people().getFirst();
        assertThat(erika.soll()).isEqualByComparingTo("8");
        assertThat(erika.saldoVm()).isEqualByComparingTo("-30.8");
        assertThat(erika.contract()).isEqualTo(new Contract(new BigDecimal("104"), Contract.Period.JAHR));
        assertThat(erika.title()).isEqualTo("Krankenschwester/Krankenpfleger");
        assertThat(erika.days().getFirst().code()).isEqualTo("F6");
        assertThat(erika.days().getFirst().marks()).containsExactly("AB");
    }

    @Test
    void extraMarkRowsBelongToTheBlockAndTheSignatureEndsTheList() {
        ImportedMonth month = read(plan("Gesamtplanung Pflege Februar 2027", "Mo", wb -> {
            person(wb, 5, "Erfunden, Erika", "160", "0", "40,00 Std./Woche", "Pflegefachkraft", "0", "-160");
            Row extra = wb.createRow(8); // 4th row of the block: column A empty
            extra.createCell(2).setCellValue("PA");
            person(wb, 9, "Ausgedacht, Anton", "160", "0", "40,00 Std./Woche", "Pflegehilfskraft", "0", "-160");
            wb.createRow(13).createCell(0).setCellValue("Unterschrift der Pflegedienstleitung:");
        }));

        assertThat(month.people()).extracting(Person::name).containsExactly("Erfunden, Erika", "Ausgedacht, Anton");
        assertThat(month.people().getFirst().days().getFirst().marks()).containsExactly("PA");
    }

    @Test
    void saldoThatDoesNotAddUpIsAWarning() {
        ImportedMonth month = read(plan("Gesamtplanung Pflege Februar 2027", "Mo", wb ->
                person(wb, 5, "Erfunden, Erika", "160", "10", "40,00 Std./Woche", "Pflegefachkraft", "150", "5")));

        assertThat(month.hasErrors()).isFalse();
        assertThat(month.problems()).singleElement().satisfies(p -> {
            assertThat(p.level()).isEqualTo(Problem.Level.WARNING);
            assertThat(p.cell()).isEqualTo("AI6");
            assertThat(p.message()).isEqualTo("Erfunden, Erika: Saldo 5,00 passt nicht zu Saldo VM + Ist − Soll = 0,00");
        });
    }

    @Test
    void contractNotUnderstoodIsAWarning() {
        ImportedMonth month = read(plan("Gesamtplanung Pflege Februar 2027", "Mo", wb ->
                person(wb, 5, "Erfunden, Erika", "160", "0", "viele Std./Monat", "Pflegefachkraft", "0", "-160")));

        assertThat(month.people().getFirst().contract()).isNull();
        assertThat(month.people().getFirst().contractText()).isEqualTo("viele Std./Monat");
        assertThat(month.problems()).extracting(Problem::message)
                .containsExactly("Erfunden, Erika: Vertrag \"viele Std./Monat\" nicht verstanden");
    }

    @Test
    void weekdaysThatDoNotFitTheMonthAreAnError() {
        // 01.02.2027 is a Monday, the file says Tuesday
        ImportedMonth month = read(plan("Gesamtplanung Pflege Februar 2027", "Di", wb ->
                person(wb, 5, "Erfunden, Erika", "160", "0", "40,00 Std./Woche", "Pflegefachkraft", "0", "-160")));

        assertThat(month.hasErrors()).isTrue();
        assertThat(month.problems().getFirst().message()).isEqualTo("Wochentag \"Di\" passt nicht zum 1.2.2027 (Mo)");
    }

    @Test
    void missingMonthIsAnError() {
        ImportedMonth month = read(plan("Gesamtplanung Pflege", "Mo", wb -> { }));

        assertThat(month.hasErrors()).isTrue();
        assertThat(month.problems()).extracting(Problem::message)
                .containsExactly("Monat und Jahr nicht gefunden (z. B. \"Dezember 2026\" in der Überschrift)");
    }

    @Test
    void missingMonthCanBeGivenByThePdl() {
        byte[] file = plan("Gesamtplanung Pflege", "Mo", wb ->
                person(wb, 5, "Erfunden, Erika", "160", "0", "40,00 Std./Woche", "Pflegefachkraft", "0", "-160"));

        ImportedMonth month = reader.read(new ByteArrayInputStream(file), YearMonth.of(2027, 2));

        assertThat(month.problems()).isEmpty();
        assertThat(month.month()).isEqualTo(YearMonth.of(2027, 2));
        assertThat(month.people()).hasSize(1);
    }

    @Test
    void monthInTheFileWinsOverTheGivenOne() {
        byte[] file = plan("Gesamtplanung Pflege Februar 2027", "Mo", wb ->
                person(wb, 5, "Erfunden, Erika", "160", "0", "40,00 Std./Woche", "Pflegefachkraft", "0", "-160"));

        assertThat(reader.read(new ByteArrayInputStream(file), YearMonth.of(2027, 3)).month())
                .isEqualTo(YearMonth.of(2027, 2));
    }

    @Test
    void numberInsteadOfANameIsAnError() {
        // old one-row layout: Nr | Name | ... -> column A has running numbers
        ImportedMonth month = read(plan("Gesamtplanung Pflege Februar 2027", "Mo", wb -> {
            Row row = wb.createRow(5);
            row.createCell(0).setCellValue(1);
            row.createCell(1).setCellValue("Erfunden, Erika");
            row.createCell(2).setCellValue("F6");
        }));

        assertThat(month.hasErrors()).isTrue();
        assertThat(month.people()).isEmpty();
        assertThat(month.problems()).singleElement().satisfies(p -> {
            assertThat(p.cell()).isEqualTo("A6");
            assertThat(p.message()).startsWith("Aufbau der Datei nicht erkannt: In Zelle A6 steht „1“ statt eines Namens.");
        });
    }

    @Test
    void notAnExcelFileIsAnError() {
        ImportedMonth month = reader.read(new ByteArrayInputStream("Name;F6;X".getBytes()));

        assertThat(month.hasErrors()).isTrue();
        assertThat(month.problems()).extracting(Problem::message)
                .containsExactly("Die Datei ist keine lesbare Excel-Datei (.xlsx oder .xls)");
    }

    @Test
    void numbersAreReadAsWritten() {
        assertThat(StandardLayoutReader.parse("169.4")).isEqualByComparingTo("169.4");
        assertThat(StandardLayoutReader.parse("169,40")).isEqualByComparingTo("169.4");
        assertThat(StandardLayoutReader.parse("-3,75")).isEqualByComparingTo("-3.75");
        assertThat(StandardLayoutReader.parse("1.234,50")).isEqualByComparingTo("1234.5");
    }

    // ---- helpers ----

    private static Person byName(List<Person> people, String name) {
        return people.stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow();
    }

    private ImportedMonth read(byte[] xlsx) {
        return reader.read(new ByteArrayInputStream(xlsx));
    }

    /**
     * A February 2027 plan in the layout of the test file: header in row 4, weekdays in row 5
     * (first day as given, then correct), people from row 6.
     */
    private static byte[] plan(String title, String firstWeekday, java.util.function.Consumer<Sheet> content) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Dienstplan");
            sheet.createRow(0).createCell(0).setCellValue(title);
            Row header = sheet.createRow(3);
            Row weekdays = sheet.createRow(4);
            header.createCell(0).setCellValue("Mitarbeiter / Qualifikation / Vertrag");
            header.createCell(1).setCellValue("Soll / Saldo VM");
            String[] names = {"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"};
            for (int d = 1; d <= 28; d++) {
                header.createCell(1 + d).setCellValue(String.valueOf(d));
                weekdays.createCell(1 + d).setCellValue(d == 1 ? firstWeekday : names[(d - 1) % 7]);
            }
            header.createCell(33).setCellValue("Ist");
            header.createCell(34).setCellValue("Saldo");
            content.accept(sheet);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A 3-row block starting at the given 0-based row; Ist in column AH, Saldo in AI. */
    private static void person(Sheet sheet, int row, String name, String soll, String saldoVm, String contract,
                               String title, String ist, String saldo) {
        Row first = sheet.createRow(row);
        first.createCell(0).setCellValue(name);
        first.createCell(1).setCellValue(soll);
        first.createCell(33).setCellValue(ist);
        first.createCell(34).setCellValue(saldo);
        Row second = sheet.createRow(row + 1);
        second.createCell(0).setCellValue(title);
        second.createCell(1).setCellValue(saldoVm);
        sheet.createRow(row + 2).createCell(0).setCellValue(contract);
    }
}
