package de.dienstplan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;

/**
 * Checks the Flyway schema on a real PostgreSQL 16 (Testcontainers). Runs as the superuser
 * (row-level security is tested separately), each test in a transaction that is rolled back.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class SchemaMigrationTest {

    private static final List<String> DATA_MODEL_TABLES = List.of(
            "home", "app_user", "building", "employee", "employee_building", "contract", "preference",
            "shift_code", "requirement", "rule", "schedule", "assignment", "month_balance", "audit_log",
            "template_rule", "import_layout", "soll_formula");

    @Autowired
    AdminDb admin;

    @Test
    void allDataModelTablesExist() {
        admin.inRollback(jdbc -> {
            List<String> tables = jdbc.queryForList("""
                    SELECT table_name FROM information_schema.tables
                    WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'
                    """, String.class);

            assertThat(tables).containsExactlyInAnyOrderElementsOf(DATA_MODEL_TABLES);
        });
    }

    /** Guards every future migration too: a new table without home_id fails this test. */
    @Test
    void everyTableExceptHomeHasNotNullHomeId() {
        admin.inRollback(jdbc -> {
            List<String> tablesWithoutHomeId = jdbc.queryForList("""
                    SELECT t.table_name FROM information_schema.tables t
                    WHERE t.table_schema = 'public' AND t.table_type = 'BASE TABLE'
                      AND t.table_name NOT IN ('home', 'flyway_schema_history')
                      AND NOT EXISTS (
                          SELECT 1 FROM information_schema.columns c
                          WHERE c.table_schema = 'public' AND c.table_name = t.table_name
                            AND c.column_name = 'home_id' AND c.is_nullable = 'NO')
                    """, String.class);

            assertThat(tablesWithoutHomeId).isEmpty();
        });
    }

    @Test
    void rowCannotPointToAnotherHomesData() {
        admin.inRollback(jdbc -> {
            UUID homeA = insertHome(jdbc, "Haus A");
            UUID homeB = insertHome(jdbc, "Haus B");
            UUID buildingOfA = insertBuilding(jdbc, homeA, "AB");

            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO employee (home_id, name, staff_group, home_building_id) VALUES (?, ?, ?, ?)",
                    homeB, "Test, Person", "HELFER", buildingOfA))
                    .isInstanceOf(DataIntegrityViolationException.class);
        });
    }

    @Test
    void onlyOneEntryPerEmployeeAndDayInAPlan() {
        admin.inRollback(jdbc -> {
            UUID home = insertHome(jdbc, "Haus A");
            UUID employee = jdbc.queryForObject(
                    "INSERT INTO employee (home_id, name, staff_group) VALUES (?, 'Test, Person', 'AZUBI') RETURNING id",
                    UUID.class, home);
            UUID code = jdbc.queryForObject("""
                    INSERT INTO shift_code (home_id, code, label, category, kind, valid_from)
                    VALUES (?, 'X', 'Frei', 'MARKER', 'MARKER', DATE '2026-01-01') RETURNING id""", UUID.class, home);
            UUID schedule = jdbc.queryForObject(
                    "INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2026-12-01', 'DRAFT') RETURNING id",
                    UUID.class, home);
            String insertCell = """
                    INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, source)
                    VALUES (?, ?, ?, DATE '2026-12-03', ?, 'IMPORT')""";
            jdbc.update(insertCell, home, schedule, employee, code);

            assertThatThrownBy(() -> jdbc.update(insertCell, home, schedule, employee, code))
                    .isInstanceOf(DataIntegrityViolationException.class);
        });
    }

    // One invalid insert per test: after an error, PostgreSQL refuses every further statement
    // in the same transaction.

    @Test
    void titleIsFreeTextAndGroupMayBeMissing() {
        admin.inRollback(jdbc -> {
            UUID home = insertHome(jdbc, "Haus A");
            UUID employee = jdbc.queryForObject("""
                    INSERT INTO employee (home_id, name, title)
                    VALUES (?, 'Test, Person', 'Krankenschwester/Krankenpfleger') RETURNING id""", UUID.class, home);

            var row = jdbc.queryForMap("SELECT title, staff_group FROM employee WHERE id = ?", employee);
            assertThat(row.get("title")).isEqualTo("Krankenschwester/Krankenpfleger");
            assertThat(row.get("staff_group")).as("Gruppe fehlt, to be set by PDL").isNull();
        });
    }

    @Test
    void rejectsUnknownGroup() {
        admin.inRollback(jdbc -> {
            UUID home = insertHome(jdbc, "Haus A");

            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO employee (home_id, name, staff_group) VALUES (?, 'Test, Person', 'ARZT')", home))
                    .isInstanceOf(DataIntegrityViolationException.class);
        });
    }

    @Test
    void contractHasFreeNameAndHoursPerWeekOrYearAsWritten() {
        admin.inRollback(jdbc -> {
            UUID home = insertHome(jdbc, "Haus A");
            UUID employee = jdbc.queryForObject(
                    "INSERT INTO employee (home_id, name, staff_group) VALUES (?, 'Test, Person', 'SONSTIGE') RETURNING id",
                    UUID.class, home);
            jdbc.update("""
                    INSERT INTO contract (home_id, employee_id, name, hours, period, valid_from)
                    VALUES (?, ?, 'Minijob', 104.00, 'JAHR', DATE '2026-12-01')""", home, employee);

            var row = jdbc.queryForMap("SELECT name, hours::text AS hours, period FROM contract WHERE employee_id = ?", employee);
            assertThat(row).containsEntry("name", "Minijob").containsEntry("hours", "104.00").containsEntry("period", "JAHR");
        });
    }

    @Test
    void rejectsUnknownContractPeriod() {
        admin.inRollback(jdbc -> {
            UUID home = insertHome(jdbc, "Haus A");
            UUID employee = jdbc.queryForObject(
                    "INSERT INTO employee (home_id, name) VALUES (?, 'Test, Person') RETURNING id", UUID.class, home);

            assertThatThrownBy(() -> jdbc.update("""
                    INSERT INTO contract (home_id, employee_id, name, hours, period, valid_from)
                    VALUES (?, ?, 'Vollzeit', 40.00, 'MONAT', DATE '2026-12-01')""", home, employee))
                    .isInstanceOf(DataIntegrityViolationException.class);
        });
    }

    @Test
    void shiftCodeMayAllowEveryGroup() {
        admin.inRollback(jdbc -> {
            UUID home = insertHome(jdbc, "Haus A");
            jdbc.update("""
                    INSERT INTO shift_code (home_id, code, label, category, kind, valid_from, allowed_qualifications)
                    VALUES (?, 'VW', 'Verwaltung', 'MARKER', 'MARKER', DATE '2026-01-01', '{VERWALTUNG,SONSTIGE}')""", home);

            assertThat(jdbc.queryForObject("SELECT allowed_qualifications::text FROM shift_code WHERE home_id = ?",
                    String.class, home)).isEqualTo("{VERWALTUNG,SONSTIGE}");
        });
    }

    @Test
    void rejectsMonthThatIsNotTheFirstDay() {
        admin.inRollback(jdbc -> {
            UUID home = insertHome(jdbc, "Haus A");

            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2026-12-15', 'DRAFT')", home))
                    .isInstanceOf(DataIntegrityViolationException.class);
        });
    }

    @Test
    void rejectsSoftRuleWithoutWeight() {
        admin.inRollback(jdbc -> {
            UUID home = insertHome(jdbc, "Haus A");

            assertThatThrownBy(() -> jdbc.update("""
                    INSERT INTO rule (home_id, type, strength, valid_from)
                    VALUES (?, 'MAX_DAYS_IN_ROW', 'SOFT', DATE '2026-01-01')""", home))
                    .isInstanceOf(DataIntegrityViolationException.class);
        });
    }

    @Test
    void splitShiftNeedsBothTimesOfTheSecondRange() {
        admin.inRollback(jdbc -> {
            UUID home = insertHome(jdbc, "Haus A");
            String insert = """
                    INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time,
                                            start_time_2, end_time_2, hours, valid_from)
                    VALUES (?, ?, 'Geteilter Dienst', 'GETEILT', 'MAIN', '06:45', '10:45', ?::time, ?::time, 9.75, DATE '2020-01-01')""";
            jdbc.update(insert, home, "GD", "15:00", "20:45");   // as in the legend: accepted

            assertThatThrownBy(() -> jdbc.update(insert, home, "GD2", "15:00", null))
                    .isInstanceOf(DataIntegrityViolationException.class);
        });
    }

    @Test
    void newCodeIsActiveAndQualificationsAndBuildingAreNotSet() {
        admin.inRollback(jdbc -> {
            UUID home = insertHome(jdbc, "Haus A");
            jdbc.update("""
                    INSERT INTO shift_code (home_id, code, label, category, kind, valid_from)
                    VALUES (?, 'Besprechung', 'Besprechung', 'MARKER', 'MARKER', DATE '2020-01-01')""", home);

            var row = jdbc.queryForMap("SELECT active, allowed_qualifications, building_id, all_buildings, break_min "
                    + "FROM shift_code WHERE home_id = ?", home);
            assertThat(row).containsEntry("active", true).containsEntry("all_buildings", false);
            assertThat(row.get("allowed_qualifications")).as("to be set by PDL").isNull();
            assertThat(row.get("building_id")).as("to be set by PDL").isNull();
            assertThat(row.get("break_min")).as("no pause in the legend").isNull();
        });
    }

    @Test
    void codeCannotBeForOneAndAllBuildingsAtOnce() {
        admin.inRollback(jdbc -> {
            UUID home = insertHome(jdbc, "Haus A");
            UUID building = insertBuilding(jdbc, home, "AB");

            assertThatThrownBy(() -> jdbc.update("""
                    INSERT INTO shift_code (home_id, code, label, category, kind, valid_from, building_id, all_buildings)
                    VALUES (?, 'F6', 'Frühdienst', 'FRUEH', 'MAIN', DATE '2020-01-01', ?, true)""", home, building))
                    .isInstanceOf(DataIntegrityViolationException.class);
        });
    }

    /** V13 again on test rows (its UPDATEs may run twice): only WF rows the PDL never saved get "ganzer Tag". */
    @Test
    void wunschfreiBecomesWholeDayUnlessThePdlSavedIt() {
        admin.inRollback(jdbc -> {
            UUID home = insertHome(jdbc, "Haus A");
            UUID untouched = insertMarker(jdbc, home, "WF", "2020-01-01");
            UUID savedByPdl = insertMarker(jdbc, home, "WF", "2021-01-01");
            UUID frei = insertMarker(jdbc, home, "X", "2020-01-01");
            jdbc.update("INSERT INTO audit_log (home_id, action, entity, entity_id) VALUES (?, 'UPDATE', 'shift_code', ?)",
                    home, savedByPdl);

            ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(jdbc.getDataSource()),
                    new ClassPathResource("db/migration/V13__wunschfrei_whole_day.sql"));

            assertThat(flags(jdbc, untouched)).isEqualTo("true true");
            assertThat(flags(jdbc, savedByPdl)).isEqualTo("true false"); // PDL value kept, still a fixed entry
            assertThat(flags(jdbc, frei)).isEqualTo("false false");
        });
    }

    private static UUID insertMarker(JdbcTemplate jdbc, UUID home, String code, String validFrom) {
        return jdbc.queryForObject("""
                INSERT INTO shift_code (home_id, code, label, category, kind, valid_from, locked, blocks_day)
                VALUES (?, ?, 'Test', 'MARKER', 'MARKER', ?::date, false, false) RETURNING id""",
                UUID.class, home, code, validFrom);
    }

    /** "locked blocks_day", e.g. "true false". */
    private static String flags(JdbcTemplate jdbc, UUID id) {
        return jdbc.queryForObject("SELECT locked || ' ' || blocks_day FROM shift_code WHERE id = ?", String.class, id);
    }

    private static UUID insertHome(JdbcTemplate jdbc, String name) {
        return jdbc.queryForObject("INSERT INTO home (name) VALUES (?) RETURNING id", UUID.class, name);
    }

    private static UUID insertBuilding(JdbcTemplate jdbc, UUID home, String code) {
        return jdbc.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, ?, ?) RETURNING id",
                UUID.class, home, code, code);
    }
}
