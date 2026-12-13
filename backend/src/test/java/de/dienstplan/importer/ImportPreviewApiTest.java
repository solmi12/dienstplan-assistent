package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.UUID;
import java.util.function.Consumer;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/**
 * Import preview on a real PostgreSQL with row-level security. The Excel is built here (February 2027,
 * layout of the test file); all names, codes and numbers are invented test data.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ImportPreviewApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000003a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000003a2");
    static final UUID PDL_B = UUID.fromString("e0000000-0000-4000-8000-0000000003b1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;
    UUID anna;
    UUID thomas;
    UUID f6;

    @BeforeEach
    void homeWithPeopleCodesAndStations() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Import Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Import Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL'), (?, ?, 'PDL')",
                homeA, PDL_A, homeA, WBL_A, homeB, PDL_B);
        db.update("INSERT INTO building (home_id, code, name, active) VALUES (?, 'AB', 'Altbau', true), (?, 'NB', 'Neubau', false)",
                homeA, homeA);
        anna = db.queryForObject("INSERT INTO employee (home_id, name, staff_group) VALUES (?, 'Müller, Anna', 'FACHKRAFT') RETURNING id",
                UUID.class, homeA);
        thomas = db.queryForObject("INSERT INTO employee (home_id, name, active_until) VALUES (?, 'Beispiel, Thomas', DATE '2025-12-31') RETURNING id",
                UUID.class, homeA);
        db.update("INSERT INTO contract (home_id, employee_id, name, hours, period, valid_from) VALUES (?, ?, 'Vollzeit', 38.5, 'WOCHE', DATE '2026-01-01')",
                homeA, anna);
        String code = """
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, hours,
                                        counts_for_care, locked, active, valid_from)
                VALUES (?, ?, ?, ?, ?, ?::time, ?::time, ?::numeric, ?, false, ?, DATE '2000-01-01') RETURNING id""";
        f6 = db.queryForObject(code, UUID.class, homeA, "F6", "Test Früh", "FRUEH", "MAIN", "06:00", "13:00", "6.50", true, true);
        db.queryForObject(code, UUID.class, homeA, "X", "Test Frei", "MARKER", "MARKER", null, null, null, false, true);
        db.queryForObject(code, UUID.class, homeA, "ALT", "Test alt", "FRUEH", "MAIN", "06:00", "13:00", "6.50", true, false);
        // home B has F9: must not make F9 known in home A
        db.queryForObject(code, UUID.class, homeB, "F9", "Test B", "FRUEH", "MAIN", "06:00", "13:00", "6.50", true, true);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "assignment", "schedule", "contract", "employee", "shift_code",
                "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    /**
     * Anna (known, other contract): F6 AB, F9 (unknown), ALT (retired). Thomas (known, left in 2025, no shifts: no question).
     * Erika (new, no contract): X, marks NB (inactive station) and XB (unknown). "Muller, Anna": similar.
     */
    static byte[] februaryPlan() {
        return plan("Gesamtplanung Pflege Februar 2027", sheet -> {
            person(sheet, 5, "Müller, Anna", "30,00 Std./Woche", "Pflegefachkraft");
            sheet.getRow(5).createCell(2).setCellValue("F6 AB");
            sheet.getRow(5).createCell(3).setCellValue("F9");
            sheet.getRow(5).createCell(4).setCellValue("ALT");
            sheet.getRow(5).createCell(5).setCellValue("F9");
            person(sheet, 9, "Beispiel, Thomas", "20,00 Std./Woche", "Pflegehilfskraft");
            person(sheet, 13, "Erfunden, Erika", null, "Betreuung");
            sheet.getRow(13).createCell(2).setCellValue("X");
            sheet.getRow(14).createCell(3).setCellValue("NB");
            sheet.getRow(14).createCell(4).setCellValue("XB");
            person(sheet, 17, "Muller, Anna", "10,00 Std./Woche", null);
        });
    }

    @Test
    void showsTheMonthAndHowEachPersonFits() throws Exception {
        preview(PDL_A, februaryPlan())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2027-02"))
                .andExpect(jsonPath("$.canImport").value(true))
                .andExpect(jsonPath("$.problems[*].message", contains(
                        "Erfunden, Erika: Vertragsstunden fehlen (z. B. \"38,50 Std./Woche\")")))
                .andExpect(jsonPath("$.problems[0].level").value("WARNING"))
                .andExpect(jsonPath("$.people[*].name", contains("Müller, Anna", "Beispiel, Thomas", "Erfunden, Erika", "Muller, Anna")))
                .andExpect(jsonPath("$.people[*].match", contains("KNOWN", "KNOWN", "NEW", "SIMILAR")))
                .andExpect(jsonPath("$.people[0].employeeId").value(anna.toString()))
                .andExpect(jsonPath("$.people[0].row").value(6))
                .andExpect(jsonPath("$.people[0].contract.hours").value("30.00"))
                .andExpect(jsonPath("$.people[0].contract.period").value("WOCHE"))
                .andExpect(jsonPath("$.people[0].soll").value(160))
                .andExpect(jsonPath("$.people[0].days", hasSize(28)))
                .andExpect(jsonPath("$.people[0].days[0].date").value("2027-02-01"))
                .andExpect(jsonPath("$.people[0].days[0].code").value("F6"))
                .andExpect(jsonPath("$.people[0].days[0].marks", contains("AB")))
                .andExpect(jsonPath("$.people[0].days[0].cell").value("C6"))
                .andExpect(jsonPath("$.people[2].employeeId").doesNotExist());
    }

    @Test
    void asksAboutEveryGap() throws Exception {
        preview(PDL_A, februaryPlan())
                .andExpect(jsonPath("$.questions[*].id", containsInAnyOrder("contract:6", "person:14",
                        "contract:14", "person:18", "code:F9", "code:ALT", "mark:XB", "mark:NB")))
                .andExpect(jsonPath("$.questions[?(@.id=='contract:6')].type").value("CONTRACT_CHANGED"))
                .andExpect(jsonPath("$.questions[?(@.id=='contract:6')].text").value(
                        "Müller, Anna: In der App steht 38,50 Std./Woche, in der Datei 30,00 Std./Woche. Datei übernehmen?"))
                .andExpect(jsonPath("$.questions[?(@.id=='contract:6')].currentContract.hours").value("38.50"))
                .andExpect(jsonPath("$.questions[?(@.id=='person:14')].type").value("NEW_PERSON"))
                .andExpect(jsonPath("$.questions[?(@.id=='person:14')].text").value(
                        "Neue Person „Erfunden, Erika“ (Betreuung): anlegen? Bitte die Gruppe wählen (Fachkraft, Helfer, …) oder später festlegen."))
                .andExpect(jsonPath("$.questions[?(@.id=='contract:14')].type").value("CONTRACT_MISSING"))
                .andExpect(jsonPath("$.questions[?(@.id=='person:18')].type").value("SIMILAR_PERSON"))
                .andExpect(jsonPath("$.questions[?(@.id=='person:18')].candidates[0].employeeId").value(anna.toString()))
                .andExpect(jsonPath("$.questions[?(@.id=='person:18')].candidates[0].contract.hours").value("38.50"))
                .andExpect(jsonPath("$.questions[?(@.id=='person:18')].candidates[0].contractDiffers").value(true))
                .andExpect(jsonPath("$.questions[?(@.id=='code:F9')].type").value("UNKNOWN_CODE"))
                .andExpect(jsonPath("$.questions[?(@.id=='code:F9')].cells[*]", contains("D6", "F6")))
                .andExpect(jsonPath("$.questions[?(@.id=='code:F9')].text").value(
                        "„F9“ ist kein bekannter Dienstcode (2×, z. B. Zelle D6). Die Zellen bleiben frei – oder einen vorhandenen Dienstcode wählen oder den Code neu anlegen?"))
                .andExpect(jsonPath("$.questions[?(@.id=='code:ALT')].text").value(
                        "Dienstcode „ALT“ ist in der Legende nicht mehr aktiv (1×, Zelle E6). Die Zellen bleiben frei – oder einen vorhandenen Dienstcode wählen oder den Code neu anlegen?"))
                .andExpect(jsonPath("$.questions[?(@.id=='mark:XB')].type").value("UNKNOWN_MARK"))
                .andExpect(jsonPath("$.questions[?(@.id=='mark:NB')].type").value("INACTIVE_STATION"));
    }

    @Test
    void knownPersonWithSameContractAndKnownCodesNeedNoQuestion() throws Exception {
        byte[] file = plan("Gesamtplanung Pflege Februar 2027", sheet -> {
            person(sheet, 5, "Müller, Anna", "38,50 Std./Woche", "Pflegefachkraft");
            sheet.getRow(5).createCell(2).setCellValue("f6"); // case does not matter
            sheet.getRow(6).createCell(2).setCellValue("AB");
            sheet.getRow(6).createCell(3).setCellValue("X");
        });
        preview(PDL_A, file)
                .andExpect(jsonPath("$.questions", hasSize(0)))
                .andExpect(jsonPath("$.canImport").value(true));
    }

    @Test
    void monthImportedBeforeIsAsked() throws Exception {
        UUID schedule = db.queryForObject("INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2027-02-01', 'CHOSEN') RETURNING id",
                UUID.class, homeA);
        db.update("INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, source) VALUES (?, ?, ?, DATE '2027-02-01', ?, 'IMPORT')",
                homeA, schedule, anna, f6);

        preview(PDL_A, februaryPlan())
                .andExpect(jsonPath("$.questions[?(@.id=='month-exists')].text").value("Februar 2027 wurde schon importiert. Ersetzen?"));
    }

    @Test
    void otherHomeSeesNobodyKnown() throws Exception {
        preview(PDL_B, februaryPlan())
                .andExpect(jsonPath("$.people[*].match", contains("NEW", "NEW", "NEW", "NEW")))
                .andExpect(jsonPath("$.questions[?(@.id=='code:F6')].type").value("UNKNOWN_CODE"))
                .andExpect(jsonPath("$.questions[?(@.id=='code:F9')]", hasSize(0)));
    }

    @Test
    void missingMonthIsAQuestionAndTheAnswerIsSentWithTheFile() throws Exception {
        byte[] file = plan("Gesamtplanung Pflege", sheet -> person(sheet, 5, "Müller, Anna", "38,50 Std./Woche", null));

        preview(PDL_A, file)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").doesNotExist())
                .andExpect(jsonPath("$.canImport").value(false))
                .andExpect(jsonPath("$.questions[0].id").value("month"))
                .andExpect(jsonPath("$.questions[0].type").value("MONTH_MISSING"));

        mvc.perform(as(PDL_A, "PDL", multipart("/api/imports/preview").file(xlsx(file)).param("month", "2027-02")))
                .andExpect(jsonPath("$.month").value("2027-02"))
                .andExpect(jsonPath("$.canImport").value(true))
                .andExpect(jsonPath("$.people[0].match").value("KNOWN"));
    }

    // ---- layout shown by the PDL (import of any layout, step B) ----

    /** The PDL's answer for {@link #oneRowPlan()}: names in B, days from D in row 3, one row each, Excel rows 4-5. */
    static final String ONE_ROW_LAYOUT = """
            {"dayHeaderRow": 3, "firstDayColumn": "D", "nameColumn": "B", "firstPersonRow": 4, "lastPersonRow": 5,
             "rowsPerPerson": 1, "contract": {"column": "C", "row": 1}}""";

    /**
     * Not the standard layout print: sheet "Plan", one row per person (Nr | Name | Vertrag | days), the days as dates
     * (01.02., 02.02., …) in row 3, a sum row below the people. Anna (known, same contract): F6 on 01.02., X on
     * 02.02.; Erika (new, no contract): F6 on 03.02.
     */
    static byte[] oneRowPlan() {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Plan");
            sheet.createRow(0).createCell(0).setCellValue("Dienstplan Februar 2027");
            Row header = sheet.createRow(2);
            header.createCell(0).setCellValue("Nr");
            header.createCell(1).setCellValue("Name");
            header.createCell(2).setCellValue("Vertrag");
            org.apache.poi.ss.usermodel.CellStyle dates = wb.createCellStyle();
            dates.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("dd.mm."));
            for (int d = 1; d <= 28; d++) {
                org.apache.poi.ss.usermodel.Cell cell = header.createCell(2 + d);
                cell.setCellValue(java.time.LocalDate.of(2027, 2, d));
                cell.setCellStyle(dates);
            }
            Row anna = sheet.createRow(3);
            anna.createCell(0).setCellValue(1);
            anna.createCell(1).setCellValue("Müller, Anna");
            anna.createCell(2).setCellValue("38,50 Std./Woche");
            anna.createCell(3).setCellValue("F6");
            anna.createCell(4).setCellValue("X");
            Row erika = sheet.createRow(4);
            erika.createCell(0).setCellValue(2);
            erika.createCell(1).setCellValue("Erfunden, Erika");
            erika.createCell(5).setCellValue("F6");
            Row sum = sheet.createRow(5);
            sum.createCell(1).setCellValue("Summe Früh");
            sum.createCell(3).setCellValue(1);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void aLayoutTheAppDoesNotKnowIsAQuestionWithTheSheetShown() throws Exception {
        preview(PDL_A, oneRowPlan())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canImport").value(false))
                .andExpect(jsonPath("$.problems[0].message").value("Kopfzeile mit den Tagen 1, 2, 3, … nicht gefunden"))
                .andExpect(jsonPath("$.questions[*].type", contains("LAYOUT_MISSING")))
                .andExpect(jsonPath("$.questions[0].id").value("layout"))
                .andExpect(jsonPath("$.layout").doesNotExist())
                .andExpect(jsonPath("$.sheet.name").value("Plan"))
                .andExpect(jsonPath("$.sheet.sheetNames", contains("Plan")))
                .andExpect(jsonPath("$.sheet.rowCount").value(6))
                .andExpect(jsonPath("$.sheet.rows", hasSize(6)))
                .andExpect(jsonPath("$.sheet.rows[1]", hasSize(0)))
                .andExpect(jsonPath("$.sheet.rows[2][3]").value("01.02."))
                .andExpect(jsonPath("$.sheet.rows[3]", contains("1", "Müller, Anna", "38,50 Std./Woche", "F6", "X")));
    }

    @Test
    void anotherSheetCanBeShownBeforeTheLayoutIsShown() throws Exception {
        byte[] file;
        try (XSSFWorkbook wb = new XSSFWorkbook(new java.io.ByteArrayInputStream(oneRowPlan()));
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            wb.createSheet("Legende").createRow(0).createCell(0).setCellValue("F6 Frühdienst");
            wb.write(out);
            file = out.toByteArray();
        }
        mvc.perform(as(PDL_A, "PDL", multipart("/api/imports/preview").file(xlsx(file)).param("sheet", "Legende")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions[*].type", contains("LAYOUT_MISSING")))
                .andExpect(jsonPath("$.sheet.name").value("Legende"))
                .andExpect(jsonPath("$.sheet.sheetNames", contains("Plan", "Legende")))
                .andExpect(jsonPath("$.sheet.rows[0][0]").value("F6 Frühdienst"));

        mvc.perform(as(PDL_A, "PDL", multipart("/api/imports/preview").file(xlsx(file)).param("sheet", "Gibtsnicht")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("sheet"))
                .andExpect(jsonPath("$.errors[0].message").value("Tabellenblatt „Gibtsnicht“ gibt es in der Datei nicht"));
    }

    @Test
    void withTheLayoutShownByThePdlTheFileIsRead() throws Exception {
        mvc.perform(as(PDL_A, "PDL", multipart("/api/imports/preview").file(xlsx(oneRowPlan())).file(layout(ONE_ROW_LAYOUT))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2027-02"))
                .andExpect(jsonPath("$.canImport").value(true))
                .andExpect(jsonPath("$.people[*].name", contains("Müller, Anna", "Erfunden, Erika")))
                .andExpect(jsonPath("$.people[*].match", contains("KNOWN", "NEW")))
                .andExpect(jsonPath("$.people[0].days[0].code").value("F6"))
                .andExpect(jsonPath("$.people[0].days[0].cell").value("D4"))
                .andExpect(jsonPath("$.people[1].row").value(5))
                .andExpect(jsonPath("$.questions[*].id", containsInAnyOrder("person:5", "contract:5")))
                .andExpect(jsonPath("$.layout.nameColumn").value("B"))
                .andExpect(jsonPath("$.layout.rowsPerPerson").value(1))
                .andExpect(jsonPath("$.layout.contract.column").value("C"))
                .andExpect(jsonPath("$.sheet.name").value("Plan"));
    }

    @Test
    void theStandardLayoutFoundByTheAppIsShown() throws Exception {
        preview(PDL_A, februaryPlan())
                .andExpect(jsonPath("$.layout.sheet").value("Dienstplan"))
                .andExpect(jsonPath("$.layout.dayHeaderRow").value(4))
                .andExpect(jsonPath("$.layout.firstDayColumn").value("C"))
                .andExpect(jsonPath("$.layout.weekdayRow").value(5))
                .andExpect(jsonPath("$.layout.nameColumn").value("A"))
                .andExpect(jsonPath("$.layout.rowsPerPerson").doesNotExist())
                .andExpect(jsonPath("$.layout.soll.column").value("B"))
                .andExpect(jsonPath("$.layout.saldoVm.row").value(2))
                .andExpect(jsonPath("$.sheet.rows[0][0]").value("Gesamtplanung Pflege Februar 2027"));
    }

    @Test
    void anIncompleteLayoutIsAReadable400AndAMissingSheetAQuestionAgain() throws Exception {
        mvc.perform(as(PDL_A, "PDL", multipart("/api/imports/preview").file(xlsx(oneRowPlan()))
                        .file(layout("{\"firstDayColumn\": \"D\", \"nameColumn\": \"1\", \"firstPersonRow\": 4}"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", contains("layout.dayHeaderRow", "layout.nameColumn")))
                .andExpect(jsonPath("$.errors[1].message").value("Spalte mit den Namen: „1“ ist keine Spalte (z. B. A, B, AF)"));

        mvc.perform(as(PDL_A, "PDL", multipart("/api/imports/preview").file(xlsx(oneRowPlan()))
                        .file(layout(ONE_ROW_LAYOUT.replace("{", "{\"sheet\": \"Gibtsnicht\", ")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canImport").value(false))
                .andExpect(jsonPath("$.problems[0].message").value("Tabellenblatt „Gibtsnicht“ gibt es in der Datei nicht"))
                .andExpect(jsonPath("$.questions[*].type", contains("LAYOUT_MISSING")));
    }

    // ---- cells with only a colour (step D) ----

    /**
     * {@link #oneRowPlan()} with orange cells without text: Anna on 05.02. (H4), Erika on 06.02. (I5); the header
     * of 07.02. and Anna's cell below it are grey (a weekend: decoration, no question).
     */
    static byte[] colouredOneRowPlan() {
        try (XSSFWorkbook wb = new XSSFWorkbook(new java.io.ByteArrayInputStream(oneRowPlan()));
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.getSheet("Plan");
            fill(wb, sheet.getRow(3).createCell(7), "FFC000");
            fill(wb, sheet.getRow(4).createCell(8), "FFC000");
            fill(wb, sheet.getRow(2).getCell(9), "D9D9D9");
            fill(wb, sheet.getRow(3).createCell(9), "D9D9D9");
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void fill(XSSFWorkbook wb, org.apache.poi.ss.usermodel.Cell cell, String rgb) {
        org.apache.poi.xssf.usermodel.XSSFCellStyle style = wb.createCellStyle();
        style.cloneStyleFrom(cell.getCellStyle());
        style.setFillForegroundColor(new org.apache.poi.xssf.usermodel.XSSFColor(java.util.HexFormat.of().parseHex(rgb)));
        style.setFillPattern(org.apache.poi.ss.usermodel.FillPatternType.SOLID_FOREGROUND);
        cell.setCellStyle(style);
    }

    @Test
    void cellsWithOnlyAColourAreAskedAboutOncePerColour() throws Exception {
        mvc.perform(as(PDL_A, "PDL", multipart("/api/imports/preview").file(xlsx(colouredOneRowPlan()))
                        .file(layout(ONE_ROW_LAYOUT))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canImport").value(true))
                .andExpect(jsonPath("$.questions[?(@.type=='UNKNOWN_COLOUR')].id", contains("colour:FFC000")))
                .andExpect(jsonPath("$.questions[?(@.id=='colour:FFC000')].code", contains("FFC000")))
                .andExpect(jsonPath("$.questions[?(@.id=='colour:FFC000')].cells[*]", contains("H4", "I5")))
                .andExpect(jsonPath("$.questions[?(@.id=='colour:FFC000')].text", contains(
                        "Zellen nur mit Farbe markiert, ohne Text (Farbe #FFC000, 2×, z. B. Zelle H4). "
                                + "Sie bleiben frei – oder einen Dienstcode für diese Farbe wählen?")))
                .andExpect(jsonPath("$.people[0].days[4].colour").value("FFC000"))
                .andExpect(jsonPath("$.people[0].days[4].code").doesNotExist())
                .andExpect(jsonPath("$.people[0].days[6].colour").doesNotExist());
    }

    static MockMultipartFile layout(String json) {
        return new MockMultipartFile("layout", "", "application/json", json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    void notAnExcelFileCannotBeImported() throws Exception {
        preview(PDL_A, "Name;F6;X".getBytes())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canImport").value(false))
                .andExpect(jsonPath("$.problems[0].level").value("ERROR"))
                .andExpect(jsonPath("$.problems[0].message").value("Die Datei ist keine lesbare Excel-Datei (.xlsx oder .xls)"));
    }

    @Test
    void emptyOrMissingFileAndBadMonthAreReadable400() throws Exception {
        preview(PDL_A, new byte[0])
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Die Datei ist leer"))
                .andExpect(jsonPath("$.errors[0].field").value("file"));
        mvc.perform(as(PDL_A, "PDL", multipart("/api/imports/preview")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Bitte eine Datei auswählen"));
        mvc.perform(as(PDL_A, "PDL", multipart("/api/imports/preview").file(xlsx(februaryPlan())).param("month", "Feb")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("month"));
    }

    @Test
    void onlyThePdlImports() throws Exception {
        preview(WBL_A, februaryPlan()).andExpect(status().isForbidden());
        mvc.perform(multipart("/api/imports/preview").file(xlsx(februaryPlan()))).andExpect(status().isUnauthorized());
    }

    @Test
    void previewSavesNothing() throws Exception {
        preview(PDL_A, februaryPlan()).andExpect(status().isOk());

        assertThat(db.queryForObject("SELECT count(*) FROM employee WHERE home_id = ?", Integer.class, homeA)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT count(*) FROM building WHERE home_id = ?", Integer.class, homeA)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT count(*) FROM schedule WHERE home_id = ?", Integer.class, homeA)).isZero();
    }

    // ---- helpers ----

    private ResultActions preview(UUID user, byte[] file) throws Exception {
        String role = user.equals(WBL_A) ? "WBL" : "PDL";
        return mvc.perform(as(user, role, multipart("/api/imports/preview").file(xlsx(file))));
    }

    static MockMultipartFile xlsx(byte[] content) {
        return new MockMultipartFile("file", "plan.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", content);
    }

    private static MockMultipartHttpServletRequestBuilder as(UUID user, String role, MockMultipartHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    /** February 2027 (starts on a Monday): header in row 4, weekdays in row 5, people from row 6. */
    static byte[] plan(String title, Consumer<Sheet> content) {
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
                weekdays.createCell(1 + d).setCellValue(names[(d - 1) % 7]);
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

    /** A 3-row block at the given 0-based row: Soll 160, Saldo VM 0, Ist 0, Saldo -160. Contract null = none. */
    static void person(Sheet sheet, int row, String name, String contract, String title) {
        Row first = sheet.createRow(row);
        first.createCell(0).setCellValue(name);
        first.createCell(1).setCellValue("160");
        first.createCell(33).setCellValue("0");
        first.createCell(34).setCellValue("-160");
        Row second = sheet.createRow(row + 1);
        if (title != null) {
            second.createCell(0).setCellValue(title);
        }
        second.createCell(1).setCellValue("0");
        if (contract != null) {
            sheet.createRow(row + 2).createCell(0).setCellValue(contract);
        }
    }
}
