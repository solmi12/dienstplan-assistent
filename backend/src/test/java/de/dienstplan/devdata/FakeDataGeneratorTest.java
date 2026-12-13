package de.dienstplan.devdata;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FakeDataGeneratorTest {

    private static final YearMonth DECEMBER = YearMonth.of(2026, 12);

    /** docs/shift-codes.csv is git-ignored (real legend): without it (CI, clean checkout) these tests are skipped. */
    @org.junit.jupiter.api.BeforeAll
    static void legendPresent() {
        org.junit.jupiter.api.Assumptions.assumeTrue(db.devdata.LegendCsv.available(),
                "docs/shift-codes.csv not present (git-ignored): tests with the real legend skipped");
    }


    @Test
    void has30WorkersInBothBuildingsWithAllQualifications() {
        FakePlan plan = FakeDataGenerator.generate(DECEMBER, 42);

        assertThat(plan.workers()).hasSize(30);
        assertThat(plan.workers()).extracting(Worker::home).contains(Building.AB, Building.NB);
        assertThat(plan.workers()).extracting(Worker::qualification).contains(Qualification.values());
    }

    @ParameterizedTest(name = "{0}, seed {1}")
    @CsvSource({"2026-12, 42", "2026-12, 7", "2027-01, 42", "2027-02, 1", "2027-03, 2027"})
    void cleanPlanBreaksNoHardRule(String month, long seed) {
        FakePlan plan = FakeDataGenerator.generate(YearMonth.parse(month), seed);

        assertThat(PlanCheck.check(plan)).isEmpty();
    }

    @Test
    void everyCellIsFilled() {
        FakePlan plan = FakeDataGenerator.generate(DECEMBER, 42);

        for (Worker w : plan.workers()) {
            for (LocalDate day : plan.days()) {
                assertThat(plan.get(w, day)).as("%s on %s", w.name(), day).isNotNull();
            }
        }
    }

    @Test
    void fixedEntriesAreLocked() {
        FakePlan plan = FakeDataGenerator.generate(DECEMBER, 42);

        List<Entry> fixed = new ArrayList<>();
        for (Worker w : plan.workers()) {
            for (LocalDate day : plan.days()) {
                Entry e = plan.get(w, day);
                if (e.code().fixedEntry()) {
                    fixed.add(e);
                }
            }
        }
        assertThat(fixed).isNotEmpty().allMatch(Entry::locked);
        assertThat(fixed).extracting(Entry::code)
                .contains(CsvLegend.UR, CsvLegend.ABS, CsvLegend.FW);
    }

    @Test
    void sameSeedGivesSamePlan() {
        FakePlan a = FakeDataGenerator.generate(DECEMBER, 42);
        FakePlan b = FakeDataGenerator.generate(DECEMBER, 42);

        for (Worker w : a.workers()) {
            for (LocalDate day : a.days()) {
                assertThat(b.get(w, day)).isEqualTo(a.get(w, day));
            }
        }
    }

    @ParameterizedTest(name = "{0}, seed {1}")
    @CsvSource({"2026-12, 42", "2027-01, 42", "2027-02, 1"})
    void errorPlanHasExactlyTheListedViolations(String month, long seed) {
        FakePlan clean = FakeDataGenerator.generate(YearMonth.parse(month), seed);

        ErrorInjector.Result result = ErrorInjector.inject(clean);

        assertThat(result.expected()).extracting(Violation::type).containsExactlyInAnyOrder(
                Violation.Type.REST_TIME, Violation.Type.MIN_FACHKRAFT,
                Violation.Type.MIN_STAFF, Violation.Type.BUILDING);
        assertThat(PlanCheck.check(result.plan())).containsExactlyInAnyOrderElementsOf(result.expected());
        assertThat(PlanCheck.check(clean)).as("clean plan stays untouched").isEmpty();
    }

    @Test
    void excelFileHasPlanAndLegend(@TempDir Path dir) throws Exception {
        FakePlan plan = FakeDataGenerator.generate(DECEMBER, 42);
        Path file = dir.resolve("plan.xlsx");

        StandardLayoutExcelWriter.write(plan, file);

        try (InputStream in = Files.newInputStream(file); Workbook wb = WorkbookFactory.create(in)) {
            Sheet sheet = wb.getSheet(StandardLayoutExcelWriter.SHEET_NAME);
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Gesamtplanung Pflege Dezember 2026");
            assertThat(sheet.getRow(StandardLayoutExcelWriter.WEEKDAY_ROW)
                    .getCell(StandardLayoutExcelWriter.FIRST_DAY_COLUMN).getStringCellValue()).isEqualTo("Di"); // 1.12.2026

            Worker first = plan.workers().get(0);
            int top = StandardLayoutExcelWriter.firstRowOf(0);
            Entry firstDay = plan.get(first, DECEMBER.atDay(1));
            assertThat(sheet.getRow(top).getCell(0).getStringCellValue()).isEqualTo(first.name());
            assertThat(sheet.getRow(top).getCell(StandardLayoutExcelWriter.FIRST_DAY_COLUMN).getStringCellValue())
                    .isEqualTo(firstDay.code().code());
            assertThat(sheet.getRow(top + 1).getCell(0).getStringCellValue()).isEqualTo(first.qualification().label);
            assertThat(sheet.getRow(top + 2).getCell(0).getStringCellValue()).endsWith(" Std./Woche");

            int lastTop = StandardLayoutExcelWriter.firstRowOf(29);
            assertThat(sheet.getRow(lastTop).getCell(0).getStringCellValue()).isEqualTo(plan.workers().get(29).name());

            List<String> legendCodes = new ArrayList<>();
            boolean inLegend = false;
            for (Row row : sheet) {
                String b = row.getCell(1) == null ? "" : row.getCell(1).toString();
                if (b.equals(StandardLayoutExcelWriter.LEGEND_TITLE)) {
                    inLegend = true;
                } else if (inLegend) {
                    legendCodes.add(b);
                }
            }
            assertThat(legendCodes).containsAll(CsvLegend.ALL.stream().map(ShiftCode::code).toList());
            assertThat(legendCodes).contains("GD");
            // only confirmed codes appear
            assertThat(legendCodes).containsAll(db.devdata.LegendCsv.confirmedRows().stream().map(db.devdata.LegendCsv.Row::code).toList());
        }
    }

    /** The fake months must be importable: the real reader reads them without any problem. */
    @Test
    void readerReadsTheFakeExcel(@TempDir Path dir) throws Exception {
        FakePlan plan = FakeDataGenerator.generate(DECEMBER, 42);
        Path file = dir.resolve("plan.xlsx");
        StandardLayoutExcelWriter.write(plan, file);

        de.dienstplan.importer.ImportedMonth month;
        try (InputStream in = Files.newInputStream(file)) {
            month = new de.dienstplan.importer.StandardLayoutReader().read(in);
        }

        assertThat(month.problems()).isEmpty();
        assertThat(month.month()).isEqualTo(DECEMBER);
        assertThat(month.people()).hasSize(30);
        for (int i = 0; i < 30; i++) {
            Worker w = plan.workers().get(i);
            de.dienstplan.importer.ImportedMonth.Person p = month.people().get(i);
            assertThat(p.name()).isEqualTo(w.name());
            assertThat(p.title()).isEqualTo(w.qualification().label);
            assertThat(p.contract().hours().doubleValue()).isEqualTo(w.weeklyHours());
            for (var day : p.days()) {
                Entry e = plan.get(w, day.date());
                assertThat(day.code()).isEqualTo(e.code().code());
                assertThat(day.marks()).isEqualTo(e.building() == null ? List.of() : List.of(e.building().name()));
            }
        }
    }
}
