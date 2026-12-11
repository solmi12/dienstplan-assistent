package de.dienstplan.importer;

import static de.dienstplan.importer.ImportPreviewApiTest.februaryPlan;
import static de.dienstplan.importer.ImportPreviewApiTest.person;
import static de.dienstplan.importer.ImportPreviewApiTest.plan;
import static de.dienstplan.importer.ImportPreviewApiTest.xlsx;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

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

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/**
 * Import with answers on a real PostgreSQL with row-level security. Same invented home and February
 * 2027 file as {@link ImportPreviewApiTest}; all names, codes and numbers are test data.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ImportApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000004a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000004a2");

    /** Answers to every question of {@link ImportPreviewApiTest#februaryPlan()}. */
    static final String ALL_ANSWERS = """
            {"answers": [
              {"questionId": "contract:6", "action": "TAKE_FILE"},
              {"questionId": "person:14", "action": "CREATE", "group": "HELFER", "homeStationCode": "XB"},
              {"questionId": "contract:14", "action": "SET", "hours": "20.00", "period": "WOCHE"},
              {"questionId": "person:18", "action": "CREATE"},
              {"questionId": "code:F9", "action": "DEFINE", "label": "Test Früh 9", "category": "FRUEH",
               "start": "09:00", "end": "15:00", "breakMinutes": 30, "hours": "5.50", "countsForCare": true,
               "blocksDay": false},
              {"questionId": "code:ALT", "action": "SKIP"},
              {"questionId": "mark:XB", "action": "CREATE_STATION", "name": "Extrabau"},
              {"questionId": "mark:NB", "action": "ACTIVATE"}
            ]}""";

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID anna;
    UUID thomas;
    UUID altbau;

    @BeforeEach
    void homeWithPeopleCodesAndStations() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Import2 Haus A') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL')",
                homeA, PDL_A, homeA, WBL_A);
        altbau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau') RETURNING id",
                UUID.class, homeA);
        db.update("INSERT INTO building (home_id, code, name, active) VALUES (?, 'NB', 'Neubau', false)", homeA);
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
        db.queryForObject(code, UUID.class, homeA, "F6", "Test Früh", "FRUEH", "MAIN", "06:00", "13:00", "6.50", true, true);
        db.queryForObject(code, UUID.class, homeA, "X", "Test Frei", "MARKER", "MARKER", null, null, null, false, true);
        db.queryForObject(code, UUID.class, homeA, "ALT", "Test alt", "FRUEH", "MAIN", "06:00", "13:00", "6.50", true, false);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "import_layout", "preference", "rule", "month_balance", "assignment", "schedule", "contract",
                "employee_building", "employee", "shift_code", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id = ?", homeA);
        }
        db.update("DELETE FROM home WHERE id = ?", homeA);
    }

    @Test
    void savesTheMonthWithTheAnswers() throws Exception {
        importMonth(februaryPlan(), ALL_ANSWERS)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.month").value("2027-02"))
                .andExpect(jsonPath("$.created.employees[*].name", contains("Erfunden, Erika", "Muller, Anna")))
                .andExpect(jsonPath("$.created.stations[*].code", contains("XB")))
                .andExpect(jsonPath("$.created.codes[*].code", contains("F9")))
                .andExpect(jsonPath("$.skipped.people", hasSize(0)))
                .andExpect(jsonPath("$.skipped.cells[*].cell", contains("E6")))
                .andExpect(jsonPath("$.skipped.cells[0].code").value("ALT"))
                .andExpect(jsonPath("$.skipped.cells[0].name").value("Müller, Anna"))
                .andExpect(jsonPath("$.preferenceSuggestions", hasSize(1)))
                .andExpect(jsonPath("$.preferenceSuggestions[0].name").value("Müller, Anna"))
                .andExpect(jsonPath("$.preferenceSuggestions[0].type").value("ONLY"))
                .andExpect(jsonPath("$.preferenceSuggestions[0].shifts", contains("FRUEH")))
                .andExpect(jsonPath("$.preferenceSuggestions[0].percent").value(100))
                .andExpect(jsonPath("$.preferenceSuggestions[0].shiftCount").value(3))
                .andExpect(jsonPath("$.ruleCheck.hardCount").isNumber())
                .andExpect(jsonPath("$.ruleCheck.violations").isArray());

        // people and contracts
        // Thomas left in 2025 and has no shifts in the file: no question, his dates stay
        assertThat(db.queryForObject("SELECT active_until::text FROM employee WHERE id = ?", String.class, thomas)).isEqualTo("2025-12-31");
        assertThat(db.queryForList("SELECT name, hours::text AS hours, valid_from::text AS from, valid_to::text AS to FROM contract WHERE employee_id = ? ORDER BY valid_from", anna))
                .containsExactly(
                        Map.of("name", "Vollzeit", "hours", "38.50", "from", "2026-01-01", "to", "2027-01-31"),
                        mapWithNullTo("30,00 Std./Woche", "30.00", "2027-02-01"));
        Map<String, Object> erika = db.queryForMap("""
                SELECT e.staff_group, b.code AS station, c.name AS contract, c.valid_from::text AS from
                FROM employee e LEFT JOIN building b ON b.id = e.home_building_id LEFT JOIN contract c ON c.employee_id = e.id
                WHERE e.home_id = ? AND e.name = 'Erfunden, Erika'""", homeA);
        assertThat(erika).containsEntry("staff_group", "HELFER").containsEntry("station", "XB")
                .containsEntry("contract", "20,00 Std./Woche").containsEntry("from", "2027-02-01");
        assertThat(db.queryForObject("""
                SELECT c.name FROM contract c JOIN employee e ON e.id = c.employee_id
                WHERE e.home_id = ? AND e.name = 'Muller, Anna'""", String.class, homeA)).isEqualTo("10,00 Std./Woche");
        assertThat(db.queryForObject("SELECT staff_group FROM employee WHERE home_id = ? AND name = 'Muller, Anna'",
                String.class, homeA)).isNull();

        // stations and codes
        assertThat(db.queryForObject("SELECT active FROM building WHERE home_id = ? AND code = 'NB'", Boolean.class, homeA)).isTrue();
        assertThat(db.queryForMap("""
                SELECT label, start_time::text AS start, hours::text AS hours, valid_from::text AS from, blocks_day
                FROM shift_code WHERE home_id = ? AND code = 'F9'""", homeA))
                .containsEntry("label", "Test Früh 9").containsEntry("start", "09:00:00").containsEntry("hours", "5.50")
                .containsEntry("from", "2027-02-01").containsEntry("blocks_day", false);

        // the month: F6 AB (1.), F9 (2. and 4.), X (Erika 1.); ALT skipped, Erika's marks without code: nothing
        List<Map<String, Object>> cells = db.queryForList("""
                SELECT e.name, a.date::text AS date, s.code, b.code AS station, a.source
                FROM assignment a JOIN employee e ON e.id = a.employee_id JOIN shift_code s ON s.id = a.shift_code_id
                LEFT JOIN building b ON b.id = a.building_id WHERE a.home_id = ? ORDER BY e.name, a.date""", homeA);
        assertThat(cells).extracting(c -> c.get("name") + " " + c.get("date") + " " + c.get("code") + " " + c.get("station"))
                .containsExactly("Erfunden, Erika 2027-02-01 X null",
                        "Müller, Anna 2027-02-01 F6 AB", "Müller, Anna 2027-02-02 F9 null", "Müller, Anna 2027-02-04 F9 null");
        assertThat(cells).allSatisfy(c -> assertThat(c.get("source")).isEqualTo("IMPORT"));
        assertThat(db.queryForObject("SELECT count(*) FROM month_balance WHERE home_id = ? AND month = DATE '2027-02-01'",
                Integer.class, homeA)).isEqualTo(4);
        assertThat(db.queryForMap("SELECT soll_hours::text AS soll, saldo_vm::text AS vm, saldo::text AS saldo FROM month_balance WHERE employee_id = ?", anna))
                .containsEntry("soll", "160.00").containsEntry("vm", "0.00").containsEntry("saldo", "-160.00");
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND action = 'IMPORT'",
                Integer.class, homeA)).isEqualTo(1);
    }

    @Test
    void marksThatAreCodesAreSavedNextToTheDaysEntry() throws Exception {
        byte[] file = ImportPreviewApiTest.plan("Gesamtplanung Pflege Februar 2027", sheet -> {
            ImportPreviewApiTest.person(sheet, 5, "Müller, Anna", "38,50 Std./Woche", "Pflegefachkraft");
            sheet.getRow(5).createCell(2).setCellValue("F6 AB");   // 1.: shift, station AB, mark X below
            sheet.getRow(6).createCell(2).setCellValue("X");
            sheet.getRow(6).createCell(3).setCellValue("X");       // 2.: only the mark = the day's entry
            sheet.getRow(5).createCell(4).setCellValue("F6 X");    // 3.: shift and mark in one cell
        });
        importMonth(file, "{\"answers\": []}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.skipped.cells", hasSize(0)));

        List<Map<String, Object>> cells = db.queryForList("""
                SELECT a.date::text AS date, s.code, b.code AS station, a.mark
                FROM assignment a JOIN shift_code s ON s.id = a.shift_code_id LEFT JOIN building b ON b.id = a.building_id
                WHERE a.home_id = ? ORDER BY a.date, a.mark""", homeA);
        assertThat(cells).extracting(c -> c.get("date") + " " + c.get("code") + " " + c.get("station") + " " + c.get("mark"))
                .containsExactly("2027-02-01 F6 AB false", "2027-02-01 X null true",
                        "2027-02-02 X null false",
                        "2027-02-03 F6 null false", "2027-02-03 X null true");

        // the plan shows the day's entry first, the mark flagged
        mvc.perform(get("/api/schedules/2027-02").with(pdl()))
                .andExpect(jsonPath("$.people[0].entries[0].code").value("F6"))
                .andExpect(jsonPath("$.people[0].entries[0].mark").value(false))
                .andExpect(jsonPath("$.people[0].entries[1].code").value("X"))
                .andExpect(jsonPath("$.people[0].entries[1].mark").value(true));

        // importing the same file again ("Ersetzen") gives the same entries, marks included
        importMonth(file, "{\"answers\": [{\"questionId\": \"month-exists\", \"action\": \"REPLACE\"}]}")
                .andExpect(status().isCreated());
        assertThat(db.queryForObject("SELECT count(*) FROM assignment WHERE home_id = ?", Integer.class, homeA)).isEqualTo(5);
    }

    @Test
    void everyMissingAnswerIsReportedAtItsQuestion() throws Exception {
        importMonth(februaryPlan(), "{\"answers\": [{\"questionId\": \"code:ALT\", \"action\": \"SKIP\"}]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder(
                        "contract:6", "person:14", "person:18", "code:F9", "mark:XB", "mark:NB")))
                .andExpect(jsonPath("$.errors[?(@.field=='person:14')].message").value("Erfunden, Erika: Antwort fehlt"))
                .andExpect(jsonPath("$.errors[?(@.field=='code:F9')].message").value("Dienstcode „F9“: Antwort fehlt"));
        assertThat(db.queryForObject("SELECT count(*) FROM schedule WHERE home_id = ?", Integer.class, homeA)).isZero();
    }

    @Test
    void badExtraFieldsAreReportedWithTheirPath() throws Exception {
        String answers = ALL_ANSWERS
                .replace("\"group\": \"HELFER\", \"homeStationCode\": \"XB\"", "\"group\": \"CHEF\", \"homeStationCode\": \"ZZ\"")
                .replace("\"blocksDay\": false", "\"start\": \"9 Uhr\"")
                .replace("{\"questionId\": \"contract:14\", \"action\": \"SET\", \"hours\": \"20.00\", \"period\": \"WOCHE\"}",
                        "{\"questionId\": \"contract:14\", \"action\": \"SET\", \"hours\": \"0\"}");
        importMonth(februaryPlan(), answers)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("person:14.group")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("person:14.homeStationCode")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("contract:14.hours")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("contract:14.period")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("code:F9.blocksDay")));
    }

    @Test
    void wrongActionForTheQuestionTypeIsRefused() throws Exception {
        importMonth(februaryPlan(), ALL_ANSWERS.replace("{\"questionId\": \"code:ALT\", \"action\": \"SKIP\"}",
                "{\"questionId\": \"code:ALT\", \"action\": \"ACTIVATE\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("code:ALT"))
                .andExpect(jsonPath("$.errors[0].message").value("Dienstcode „ALT“: Antwort „ACTIVATE“ passt nicht. Erlaubt: DEFINE, USE_CODE, SKIP"));
    }

    @Test
    void answerToAQuestionThatNoLongerExistsMeansReload() throws Exception {
        importMonth(februaryPlan(), ALL_ANSWERS.replace("\"code:ALT\"", "\"code:WEG\""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(
                        "Die Datei oder die Daten haben sich seit der Vorschau geändert. Bitte Vorschau neu laden."));
    }

    @Test
    void matchOnASimilarPersonNeedsTheContractChoiceAndMayNotTakeAnEmployeeTwice() throws Exception {
        String match = ALL_ANSWERS.replace("{\"questionId\": \"person:18\", \"action\": \"CREATE\"}",
                "{\"questionId\": \"person:18\", \"action\": \"MATCH\", \"employeeId\": \"" + anna + "\"}");
        importMonth(februaryPlan(), match)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", contains("person:18.contract")));

        importMonth(februaryPlan(), match.replace("\"employeeId\": \"" + anna + "\"",
                        "\"employeeId\": \"" + anna + "\", \"contract\": \"KEEP\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("person:18"))
                .andExpect(jsonPath("$.errors[0].message").value(
                        "Müller, Anna und Muller, Anna wären dieselbe Person in der App. Bitte eine davon anders zuordnen."));
    }

    @Test
    void refusalWhileSavingUndoesEverything() throws Exception {
        // Anna's contract in the app starts on the 1st: a new contract from the 1st is refused by employees
        db.update("UPDATE contract SET valid_from = DATE '2027-02-01' WHERE employee_id = ?", anna);

        importMonth(februaryPlan(), ALL_ANSWERS)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("contract:6"));

        assertThat(db.queryForObject("SELECT count(*) FROM building WHERE home_id = ?", Integer.class, homeA)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT count(*) FROM shift_code WHERE home_id = ? AND code = 'F9'", Integer.class, homeA)).isZero();
        assertThat(db.queryForObject("SELECT active_until::text FROM employee WHERE id = ?", String.class, thomas)).isEqualTo("2025-12-31");
        assertThat(db.queryForObject("SELECT count(*) FROM schedule WHERE home_id = ?", Integer.class, homeA)).isZero();
    }

    @Test
    void secondImportOfTheMonthReplacesTheFirst() throws Exception {
        importMonth(februaryPlan(), ALL_ANSWERS).andExpect(status().isCreated());

        // without REPLACE: the month-exists question is unanswered
        importMonth(februaryPlan(), "{\"answers\": [{\"questionId\": \"code:ALT\", \"action\": \"SKIP\"}]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", contains("month-exists")));

        importMonth(februaryPlan(), """
                {"answers": [{"questionId": "month-exists", "action": "REPLACE"},
                             {"questionId": "code:ALT", "action": "SKIP"}]}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created.employees", hasSize(0)));

        assertThat(db.queryForObject("SELECT count(*) FROM schedule WHERE home_id = ?", Integer.class, homeA)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT count(*) FROM assignment WHERE home_id = ?", Integer.class, homeA)).isEqualTo(4);
        assertThat(db.queryForObject("SELECT count(*) FROM month_balance WHERE home_id = ?", Integer.class, homeA)).isEqualTo(4);
    }

    // ---- months the PDL opened in the app (M5 step 2) ----

    @Test
    void emptyPlanOpenedInTheAppGivesWayToTheImport() throws Exception {
        db.update("INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2027-02-01', 'PLANNING')", homeA);

        importMonth(februaryPlan(), ALL_ANSWERS).andExpect(status().isCreated());

        assertThat(db.queryForList("SELECT status FROM schedule WHERE home_id = ?", String.class, homeA)).containsExactly("CHOSEN");
    }

    /** A month the PDL opened in the app: Anna has Urlaub on 01.02. (the file says F6) and X on 05.02. (file empty). */
    private UUID planningWithAppEntries() {
        UUID planning = db.queryForObject("INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2027-02-01', 'PLANNING') RETURNING id",
                UUID.class, homeA);
        UUID urlaub = db.queryForObject("""
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, counts_for_care, locked, blocks_day, active, valid_from)
                VALUES (?, 'UR', 'Urlaub Test', 'ABWESEND', 'MAIN', '08:00', '08:00', false, true, true, true, DATE '2000-01-01') RETURNING id""",
                UUID.class, homeA);
        UUID frei = db.queryForObject("SELECT id FROM shift_code WHERE home_id = ? AND code = 'X'", UUID.class, homeA);
        String entry = "INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, locked, source) VALUES (?, ?, ?, ?::date, ?, ?, 'MANUAL')";
        db.update(entry, homeA, planning, anna, "2027-02-01", urlaub, true);
        db.update(entry, homeA, planning, anna, "2027-02-05", frei, false);
        return planning;
    }

    private String conflictId() {
        return "entry:6:2027-02-01:" + anna;
    }

    private String allAnswersAnd(String extra) {
        return ALL_ANSWERS.substring(0, ALL_ANSWERS.lastIndexOf(']')) + ", " + extra + "]}";
    }

    @Test
    void previewAsksWhenTheFileDiffersFromAnAppEntry() throws Exception {
        planningWithAppEntries();

        mvc.perform(multipart("/api/imports/preview").file(xlsx(februaryPlan())).with(pdl()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canImport").value(true))
                .andExpect(jsonPath("$.questions[?(@.type == 'ENTRY_CONFLICT')].id", contains(conflictId())))
                .andExpect(jsonPath("$.questions[?(@.type == 'ENTRY_CONFLICT')].text", contains(
                        "Müller, Anna am Mo 01.02.: in der App UR (Urlaub Test), in der Datei F6. Was soll gelten?")))
                .andExpect(jsonPath("$.questions[?(@.type == 'ENTRY_CONFLICT')].conflict.employeeId", contains(anna.toString())))
                .andExpect(jsonPath("$.questions[?(@.type == 'ENTRY_CONFLICT')].conflict.date", contains("2027-02-01")))
                .andExpect(jsonPath("$.questions[?(@.type == 'ENTRY_CONFLICT')].conflict.appCode", contains("UR")))
                .andExpect(jsonPath("$.questions[?(@.type == 'ENTRY_CONFLICT')].conflict.fileCode", contains("F6")))
                .andExpect(jsonPath("$.questions[?(@.type == 'ENTRY_CONFLICT')].conflict.recommended", contains("KEEP_APP")))
                .andExpect(jsonPath("$.questions[?(@.type == 'ENTRY_CONFLICT')].row", contains(6)));

        importMonth(februaryPlan(), ALL_ANSWERS)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", contains(conflictId())))
                .andExpect(jsonPath("$.errors[0].message").value("Müller, Anna am 01.02.2027: Antwort fehlt"));
    }

    @Test
    void keepAppLeavesTheAppEntriesAndTheMonthBecomesImported() throws Exception {
        UUID planning = planningWithAppEntries();

        importMonth(februaryPlan(), allAnswersAnd("{\"questionId\": \"" + conflictId() + "\", \"action\": \"KEEP_APP\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.scheduleId").value(planning.toString()))
                .andExpect(jsonPath("$.keptAppEntries", hasSize(1)))
                .andExpect(jsonPath("$.keptAppEntries[0].name").value("Müller, Anna"))
                .andExpect(jsonPath("$.keptAppEntries[0].date").value("2027-02-01"))
                .andExpect(jsonPath("$.keptAppEntries[0].appCode").value("UR"))
                .andExpect(jsonPath("$.keptAppEntries[0].fileCode").value("F6"));

        assertThat(db.queryForList("SELECT status FROM schedule WHERE home_id = ?", String.class, homeA)).containsExactly("CHOSEN");
        assertThat(entryOf(anna, "2027-02-01")).isEqualTo("UR MANUAL");
        assertThat(entryOf(anna, "2027-02-05")).isEqualTo("X MANUAL");   // file empty that day: kept, no question
        assertThat(entryOf(anna, "2027-02-02")).isEqualTo("F9 IMPORT");  // the rest comes from the file
    }

    @Test
    void takeFileReplacesTheAppEntry() throws Exception {
        planningWithAppEntries();

        importMonth(februaryPlan(), allAnswersAnd("{\"questionId\": \"" + conflictId() + "\", \"action\": \"TAKE_FILE\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.keptAppEntries", hasSize(0)));

        assertThat(entryOf(anna, "2027-02-01")).isEqualTo("F6 IMPORT");
        assertThat(entryOf(anna, "2027-02-05")).isEqualTo("X MANUAL");
    }

    @Test
    void replacingAnImportedMonthKeepsTheAppEntries() throws Exception {
        planningWithAppEntries();
        String keep = "{\"questionId\": \"" + conflictId() + "\", \"action\": \"KEEP_APP\"}";
        importMonth(februaryPlan(), allAnswersAnd(keep)).andExpect(status().isCreated());

        importMonth(februaryPlan(), """
                {"answers": [{"questionId": "month-exists", "action": "REPLACE"},
                             {"questionId": "code:ALT", "action": "SKIP"}, %s]}""".formatted(keep))
                .andExpect(status().isCreated());

        assertThat(db.queryForObject("SELECT count(*) FROM schedule WHERE home_id = ?", Integer.class, homeA)).isEqualTo(1);
        assertThat(entryOf(anna, "2027-02-01")).isEqualTo("UR MANUAL");
        assertThat(entryOf(anna, "2027-02-05")).isEqualTo("X MANUAL");
        assertThat(entryOf(anna, "2027-02-02")).isEqualTo("F9 IMPORT");
    }

    /** "code source" of the person's entry that day. */
    private String entryOf(UUID employee, String date) {
        return db.queryForObject("""
                SELECT c.code || ' ' || a.source FROM assignment a JOIN shift_code c ON c.id = a.shift_code_id
                WHERE a.employee_id = ? AND a.date = ?::date""", String.class, employee, date);
    }

    /** Thomas: Früh 14, Spät 2, Nacht 2, Geteilt 2 = Früh 70 %; "kann nur" would need all four -> "lieber Früh". */
    private byte[] thomasMostlyFrueh() {
        String code = """
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, hours,
                                        counts_for_care, locked, active, valid_from)
                VALUES (?, ?, 'Test', ?, 'MAIN', '06:00', '13:00', 6.5, true, false, true, DATE '2000-01-01')""";
        db.update(code, homeA, "S", "SPAET");
        db.update(code, homeA, "N", "NACHT");
        db.update(code, homeA, "G", "GETEILT");
        db.update("UPDATE employee SET active_until = NULL WHERE id = ?", thomas);
        return plan("Gesamtplanung Pflege Februar 2027", sheet -> {
            person(sheet, 5, "Müller, Anna", "38,50 Std./Woche", null);
            sheet.getRow(5).createCell(2).setCellValue("S");
            person(sheet, 9, "Beispiel, Thomas", null, null);
            String[] codes = {"F6", "F6", "F6", "F6", "F6", "F6", "F6", "F6", "F6", "F6", "F6", "F6", "F6", "F6",
                    "S", "S", "N", "N", "G", "G"};
            for (int d = 0; d < codes.length; d++) {
                sheet.getRow(9).createCell(2 + d).setCellValue(codes[d]);
            }
        });
    }

    private static final String THOMAS_ANSWERS = "{\"answers\": [{\"questionId\": \"contract:10\", \"action\": \"LATER\"}]}";

    @Test
    void learnsLieberKeepsConfirmedAndReplacesOldSuggestions() throws Exception {
        db.update("INSERT INTO preference (home_id, employee_id, type, value, strength, confirmed) VALUES (?, ?, 'ONLY', 'NACHT', 'HARD', true)",
                homeA, anna);
        db.update("INSERT INTO preference (home_id, employee_id, type, value, strength, confirmed) VALUES (?, ?, 'ONLY', 'SPAET', 'HARD', false)",
                homeA, thomas);

        importMonth(thomasMostlyFrueh(), THOMAS_ANSWERS)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.preferenceSuggestions[*].name", contains("Beispiel, Thomas")))
                .andExpect(jsonPath("$.preferenceSuggestions[0].type").value("LIKES"))
                .andExpect(jsonPath("$.preferenceSuggestions[0].shifts", contains("FRUEH")))
                .andExpect(jsonPath("$.preferenceSuggestions[0].percent").value(70))
                .andExpect(jsonPath("$.preferenceSuggestions[0].shiftCount").value(20));

        // Anna: confirmed "kann nur Nacht" untouched (learning would say Spät)
        assertThat(db.queryForMap("SELECT value, confirmed FROM preference WHERE employee_id = ? AND type = 'ONLY'", anna))
                .containsEntry("value", "NACHT").containsEntry("confirmed", true);
        // Thomas: old unconfirmed "kann nur Spät" removed, "lieber Früh" suggested
        assertThat(db.queryForList("SELECT type, value, confirmed, strength FROM preference WHERE employee_id = ? ORDER BY type", thomas))
                .containsExactly(Map.of("type", "LIKES", "value", "FRUEH", "confirmed", false, "strength", "SOFT"));
    }

    @Test
    void pdlSettingDecidesTheLearning() throws Exception {
        // minimum 30 shifts (a test value): Thomas has 20, Anna 1 -> nothing is suggested
        db.update("""
                INSERT INTO rule (home_id, type, params, strength, valid_from, active)
                VALUES (?, 'PREFERENCE_LEARNING', '{"onlyPercent": 90, "likesPercent": 70, "minShifts": 30}', 'HARD', DATE '2000-01-01', true)""",
                homeA);
        importMonth(thomasMostlyFrueh(), THOMAS_ANSWERS)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.preferenceSuggestions", hasSize(0)));
        assertThat(db.queryForObject("SELECT count(*) FROM preference WHERE home_id = ?", Integer.class, homeA)).isZero();
    }

    @Test
    void skippedPersonGetsNoShiftsAndIsListed() throws Exception {
        byte[] file = plan("Gesamtplanung Pflege Februar 2027", sheet -> {
            person(sheet, 5, "Erfunden, Erika", "20,00 Std./Woche", null);
            sheet.getRow(5).createCell(2).setCellValue("F6");
        });
        importMonth(file, "{\"answers\": [{\"questionId\": \"person:6\", \"action\": \"SKIP\"}]}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.skipped.people[0].name").value("Erfunden, Erika"))
                .andExpect(jsonPath("$.skipped.cells", hasSize(0)));
        assertThat(db.queryForObject("SELECT count(*) FROM assignment WHERE home_id = ?", Integer.class, homeA)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM employee WHERE home_id = ?", Integer.class, homeA)).isEqualTo(2);
    }

    // ---- shifts outside "Aktiv ab"/"Aktiv bis" (user decision 2026-11-30) ----

    /** Thomas (left 31.12.2025) has F6 on 01.02. (C6) and 03.02. (E6). */
    private static byte[] thomasInFebruary(String name) {
        return plan("Gesamtplanung Pflege Februar 2027", sheet -> {
            person(sheet, 5, name, "20,00 Std./Woche", null);
            sheet.getRow(5).createCell(2).setCellValue("F6");
            sheet.getRow(5).createCell(4).setCellValue("F6");
        });
    }

    @Test
    void previewAsksAboutShiftsOutsideTheDatesWithoutRecommendation() throws Exception {
        mvc.perform(multipart("/api/imports/preview").file(xlsx(thomasInFebruary("Beispiel, Thomas"))).with(pdl()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions[*].id", contains("dates:6:" + thomas)))
                .andExpect(jsonPath("$.questions[0].type").value("OUTSIDE_DATES"))
                .andExpect(jsonPath("$.questions[0].text").value(
                        "Beispiel, Thomas ist nur bis 31.12.2025 aktiv, die Datei hat aber Einträge am Mo 01.02., Mi 03.02. "
                                + "Aktiv ab/bis erweitern oder diese Einträge überspringen?"))
                .andExpect(jsonPath("$.questions[0].cells", contains("C6", "E6")))
                .andExpect(jsonPath("$.questions[0].activeDates.employeeId").value(thomas.toString()))
                .andExpect(jsonPath("$.questions[0].activeDates.activeUntil").value("2025-12-31"))
                .andExpect(jsonPath("$.questions[0].activeDates.firstDay").value("2027-02-01"))
                .andExpect(jsonPath("$.questions[0].activeDates.lastDay").value("2027-02-03"))
                .andExpect(jsonPath("$.questions[0].activeDates.proposedFrom").value("2000-01-01"))
                .andExpect(jsonPath("$.questions[0].activeDates.proposedUntil").value("2027-02-03"))
                .andExpect(jsonPath("$.questions[0].conflict").doesNotExist());
    }

    @Test
    void extendDatesWidensThemAndImportsTheShifts() throws Exception {
        importMonth(thomasInFebruary("Beispiel, Thomas"), "{\"answers\": [{\"questionId\": \"dates:6:{thomas}\", \"action\": \"EXTEND_DATES\"}]}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.skipped.cells", hasSize(0)))
                .andExpect(jsonPath("$.ruleCheck.violations[?(@.rule == 'ACTIVE_DATES')]", hasSize(0)));
        assertThat(db.queryForObject("SELECT active_until::text FROM employee WHERE id = ?", String.class, thomas)).isEqualTo("2027-02-03");
        assertThat(db.queryForObject("SELECT count(*) FROM assignment WHERE employee_id = ?", Integer.class, thomas)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND action = 'ACTIVE_DATES'", Integer.class, homeA))
                .isEqualTo(1);
    }

    @Test
    void skipShiftsLeavesTheDatesAndListsTheCells() throws Exception {
        importMonth(thomasInFebruary("Beispiel, Thomas"), "{\"answers\": [{\"questionId\": \"dates:6:{thomas}\", \"action\": \"SKIP_SHIFTS\"}]}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.skipped.cells[*].cell", contains("C6", "E6")));
        assertThat(db.queryForObject("SELECT active_until::text FROM employee WHERE id = ?", String.class, thomas)).isEqualTo("2025-12-31");
        assertThat(db.queryForObject("SELECT count(*) FROM assignment WHERE employee_id = ?", Integer.class, thomas)).isZero();
    }

    @Test
    void outsideDatesNeedsAnAnswerOnlyForTheMatchedEmployee() throws Exception {
        importMonth(thomasInFebruary("Beispiel, Thomas"), "{\"answers\": []}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", contains("dates:6:" + thomas)))
                .andExpect(jsonPath("$.errors[0].message").value("Beispiel, Thomas: Antwort fehlt"));
        importMonth(thomasInFebruary("Beispiel, Thomas"), "{\"answers\": [{\"questionId\": \"dates:6:{thomas}\", \"action\": \"KEEP_APP\"}]}")
                .andExpect(status().isBadRequest());

        // "Beispiel, Tomas" is similar to Thomas: matched, the dates question must be answered; created new, it is not needed
        String match = "{\"questionId\": \"person:6\", \"action\": \"MATCH\", \"employeeId\": \"{thomas}\", \"activate\": false}";
        importMonth(thomasInFebruary("Beispiel, Tomas"), "{\"answers\": [" + match + "]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", contains("dates:6:" + thomas)));
        importMonth(thomasInFebruary("Beispiel, Tomas"), "{\"answers\": [" + match
                        + ", {\"questionId\": \"dates:6:{thomas}\", \"action\": \"EXTEND_DATES\"}]}")
                .andExpect(status().isCreated());
        assertThat(db.queryForObject("SELECT count(*) FROM assignment WHERE employee_id = ?", Integer.class, thomas)).isEqualTo(2);
    }

    @Test
    void newPersonFromTheFileIsActiveFromTheFirstOfTheMonth() throws Exception {
        byte[] file = plan("Gesamtplanung Pflege Februar 2027", sheet -> {
            person(sheet, 5, "Erfunden, Erika", "20,00 Std./Woche", null);
            sheet.getRow(5).createCell(2).setCellValue("F6");
        });
        importMonth(file, "{\"answers\": [{\"questionId\": \"person:6\", \"action\": \"CREATE\"}]}").andExpect(status().isCreated());
        assertThat(db.queryForMap("SELECT active_from::text AS f, active_until FROM employee WHERE home_id = ? AND name = 'Erfunden, Erika'", homeA))
                .containsEntry("f", "2027-02-01").containsEntry("active_until", null);
    }

    @Test
    void aFileReadWithTheLayoutShownByThePdlIsImported() throws Exception {
        String answers = """
                {"answers": [{"questionId": "person:5", "action": "CREATE", "group": "HELFER"},
                             {"questionId": "contract:5", "action": "LATER"}]}""";
        mvc.perform(multipart("/api/imports").file(xlsx(ImportPreviewApiTest.oneRowPlan())).file(answers(answers))
                        .file(ImportPreviewApiTest.layout(ImportPreviewApiTest.ONE_ROW_LAYOUT)).with(pdl()))
                .andExpect(status().isCreated());

        assertThat(db.queryForList("""
                SELECT e.name, a.date::text AS date, c.code FROM assignment a JOIN employee e ON e.id = a.employee_id
                JOIN shift_code c ON c.id = a.shift_code_id WHERE a.home_id = ? ORDER BY a.date""", homeA))
                .containsExactly(Map.of("name", "Müller, Anna", "date", "2027-02-01", "code", "F6"),
                        Map.of("name", "Müller, Anna", "date", "2027-02-02", "code", "X"),
                        Map.of("name", "Erfunden, Erika", "date", "2027-02-03", "code", "F6"));
    }

    @Test
    void withoutTheLayoutSuchAFileCannotBeImported() throws Exception {
        mvc.perform(multipart("/api/imports").file(xlsx(ImportPreviewApiTest.oneRowPlan())).file(answers("{\"answers\": []}"))
                        .with(pdl()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("layout"))
                .andExpect(jsonPath("$.detail").value("Der Aufbau der Datei wurde nicht verstanden: Kopfzeile mit den Tagen 1, 2, 3, … "
                        + "nicht gefunden. Bitte zeigen, wo die Namen, die Tage und die Dienste stehen."));
    }

    // ---- remembered layouts (import of any layout, step C) ----

    private static final String ONE_ROW_ANSWERS = """
            {"answers": [{"questionId": "person:5", "action": "CREATE", "group": "HELFER"},
                         {"questionId": "contract:5", "action": "LATER"}]}""";

    /** The second import of the same file: Erika is known now, her contract still missing. */
    private static final String REPLACE_ONE_ROW = """
            {"answers": [{"questionId": "month-exists", "action": "REPLACE"},
                         {"questionId": "contract:5", "action": "LATER"}]}""";

    private ResultActions importOneRowPlan(String answers, String layout) throws Exception {
        var request = multipart("/api/imports").file(xlsx(ImportPreviewApiTest.oneRowPlan())).file(answers(answers));
        if (layout != null) {
            request = request.file(ImportPreviewApiTest.layout(layout));
        }
        return mvc.perform(request.with(pdl()));
    }

    @Test
    void theShownLayoutIsRememberedAndReadsTheNextFileOfTheSameKind() throws Exception {
        String id = com.jayway.jsonpath.JsonPath.read(importOneRowPlan(ONE_ROW_ANSWERS, ImportPreviewApiTest.ONE_ROW_LAYOUT)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.layout.name").value("Aufbau aus plan.xlsx"))
                .andExpect(jsonPath("$.layout.created").value(true))
                .andReturn().getResponse().getContentAsString(), "$.layout.id");
        assertThat(db.queryForObject("SELECT layout->>'nameColumn' FROM import_layout WHERE home_id = ?", String.class, homeA))
                .isEqualTo("B");
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND entity = 'import_layout'",
                Integer.class, homeA)).isEqualTo(1);

        // the next file of the same kind: no layout question, the saved layout is named
        mvc.perform(multipart("/api/imports/preview").file(xlsx(ImportPreviewApiTest.oneRowPlan())).with(pdl()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canImport").value(true))
                .andExpect(jsonPath("$.questions[*].type", containsInAnyOrder("MONTH_EXISTS", "CONTRACT_MISSING")))
                .andExpect(jsonPath("$.savedLayout.id").value(id))
                .andExpect(jsonPath("$.savedLayout.name").value("Aufbau aus plan.xlsx"))
                .andExpect(jsonPath("$.layout.nameColumn").value("B"));

        importOneRowPlan(REPLACE_ONE_ROW, null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.layout.id").value(id))
                .andExpect(jsonPath("$.layout.created").value(false));
        assertThat(db.queryForObject("SELECT count(*) FROM assignment WHERE home_id = ?", Integer.class, homeA)).isEqualTo(3);
    }

    @Test
    void theSameLayoutWrittenDifferentlyIsSavedOnce() throws Exception {
        importOneRowPlan(ONE_ROW_ANSWERS, ImportPreviewApiTest.ONE_ROW_LAYOUT.replace("\"D\"", "\" d \"").replace("\"B\"", "\"b\""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.layout.created").value(true));
        importOneRowPlan(REPLACE_ONE_ROW,
                ImportPreviewApiTest.ONE_ROW_LAYOUT)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.layout.created").value(false));
        assertThat(db.queryForObject("SELECT count(*) FROM import_layout WHERE home_id = ?", Integer.class, homeA)).isEqualTo(1);
    }

    @Test
    void aFileTheAppReadsItselfLeavesTheSavedLayoutsAlone() throws Exception {
        importOneRowPlan(ONE_ROW_ANSWERS, ImportPreviewApiTest.ONE_ROW_LAYOUT).andExpect(status().isCreated());

        mvc.perform(multipart("/api/imports/preview").file(xlsx(februaryPlan())).with(pdl()))
                .andExpect(jsonPath("$.savedLayout").doesNotExist())
                .andExpect(jsonPath("$.layout.nameColumn").value("A"))
                .andExpect(jsonPath("$.people", hasSize(4)));
    }

    // ---- unreadable cells (step D) ----

    private ResultActions importColoured(String colourAnswer) throws Exception {
        String answers = ONE_ROW_ANSWERS.replace("]}", ", " + colourAnswer + "]}");
        return mvc.perform(multipart("/api/imports").file(xlsx(ImportPreviewApiTest.colouredOneRowPlan()))
                .file(answers(answers)).file(ImportPreviewApiTest.layout(ImportPreviewApiTest.ONE_ROW_LAYOUT)).with(pdl()));
    }

    private List<Map<String, Object>> savedCells() {
        return db.queryForList("""
                SELECT e.name, a.date::text AS date, c.code FROM assignment a JOIN employee e ON e.id = a.employee_id
                JOIN shift_code c ON c.id = a.shift_code_id WHERE a.home_id = ? ORDER BY a.date""", homeA);
    }

    @Test
    void aColourThePdlGivesACodeIsSavedWithIt() throws Exception {
        importColoured("{\"questionId\": \"colour:FFC000\", \"action\": \"USE_CODE\", \"code\": \"x\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.skipped.cells", hasSize(0)));

        assertThat(savedCells()).containsExactly(Map.of("name", "Müller, Anna", "date", "2027-02-01", "code", "F6"),
                Map.of("name", "Müller, Anna", "date", "2027-02-02", "code", "X"),
                Map.of("name", "Erfunden, Erika", "date", "2027-02-03", "code", "F6"),
                Map.of("name", "Müller, Anna", "date", "2027-02-05", "code", "X"),
                Map.of("name", "Erfunden, Erika", "date", "2027-02-06", "code", "X"));
    }

    @Test
    void aColourLeftFreiIsListedAndNotSaved() throws Exception {
        importColoured("{\"questionId\": \"colour:FFC000\", \"action\": \"SKIP\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.skipped.cells[*].cell", contains("H4", "I5")))
                .andExpect(jsonPath("$.skipped.cells[0].code").value("#FFC000"));

        assertThat(savedCells()).hasSize(3);
    }

    @Test
    void aColourNeedsAnAnswerAndACodeOfTheLegend() throws Exception {
        importColoured("{\"questionId\": \"colour:FFC000\", \"action\": \"USE_CODE\", \"code\": \"GIBTSNICHT\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("colour:FFC000.code"))
                .andExpect(jsonPath("$.errors[0].message").value("Farbe #FFC000: „GIBTSNICHT“ gibt es in der Legende für 02/2027 nicht"));
        importColoured("{\"questionId\": \"colour:FFC000\", \"action\": \"USE_CODE\", \"code\": \"ALT\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("colour:FFC000.code"));
        importColoured("{\"questionId\": \"colour:FFC000\", \"action\": \"DEFINE\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("Farbe #FFC000: Antwort „DEFINE“ passt nicht. Erlaubt: USE_CODE, SKIP"));
        mvc.perform(multipart("/api/imports").file(xlsx(ImportPreviewApiTest.colouredOneRowPlan())).file(answers(ONE_ROW_ANSWERS))
                        .file(ImportPreviewApiTest.layout(ImportPreviewApiTest.ONE_ROW_LAYOUT)).with(pdl()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", contains("colour:FFC000")));
    }

    @Test
    void aColourOnADayOutsideTheDatesIsNeverSaved() throws Exception {
        db.update("UPDATE employee SET active_until = DATE '2027-02-04' WHERE id = ?", anna);

        importColoured("{\"questionId\": \"colour:FFC000\", \"action\": \"USE_CODE\", \"code\": \"X\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.skipped.cells[*].cell", contains("H4")));
    }

    @Test
    void unknownTextMayStandForACodeOfTheLegend() throws Exception {
        importMonth(februaryPlan(), ALL_ANSWERS.replaceAll("\\{\"questionId\": \"code:F9\"[^}]*}",
                "{\"questionId\": \"code:F9\", \"action\": \"USE_CODE\", \"code\": \"F6\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created.codes", hasSize(0)));

        assertThat(db.queryForObject("SELECT count(*) FROM shift_code WHERE home_id = ? AND code = 'F9'", Integer.class, homeA))
                .isZero();
        assertThat(db.queryForObject("""
                SELECT count(*) FROM assignment a JOIN shift_code c ON c.id = a.shift_code_id
                WHERE a.home_id = ? AND c.code = 'F6'""", Integer.class, homeA)).isGreaterThanOrEqualTo(2);
    }

    @Test
    void onlyThePdlImportsAndAnswersArePartOfTheRequest() throws Exception {
        mvc.perform(multipart("/api/imports").file(xlsx(februaryPlan())).file(answers(ALL_ANSWERS))
                        .with(jwt().jwt(j -> j.subject(WBL_A.toString())).authorities(new SimpleGrantedAuthority("ROLE_WBL"))))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/api/imports").file(xlsx(februaryPlan())).with(pdl()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("answers"));
    }

    // ---- helpers ----

    private ResultActions importMonth(byte[] file, String answers) throws Exception {
        // {thomas}: his id, part of the OUTSIDE_DATES question id
        return mvc.perform(multipart("/api/imports").file(xlsx(file)).file(answers(answers.replace("{thomas}", thomas.toString())))
                .with(pdl()));
    }

    private static MockMultipartFile answers(String json) {
        return new MockMultipartFile("answers", "", "application/json", json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor pdl() {
        return jwt().jwt(j -> j.subject(PDL_A.toString())).authorities(new SimpleGrantedAuthority("ROLE_PDL"));
    }

    private static Map<String, Object> mapWithNullTo(String name, String hours, String from) {
        Map<String, Object> row = new java.util.HashMap<>();
        row.put("name", name);
        row.put("hours", hours);
        row.put("from", from);
        row.put("to", null);
        return row;
    }
}
