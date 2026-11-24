package de.dienstplan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Checks the Flyway schema on a real PostgreSQL 16 (Testcontainers). Runs as the superuser
 * (row-level security is tested separately), each test in a transaction that is rolled back.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class SchemaMigrationTest {

    private static final List<String> DATA_MODEL_TABLES = List.of(
            "home", "app_user", "building", "employee", "employee_building", "contract", "preference",
            "shift_code", "requirement", "rule", "schedule", "assignment", "month_balance", "audit_log");

    @Autowired
    AdminDb admin;

    @Test
    void allFourteenTablesExist() {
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
                    "INSERT INTO employee (home_id, name, qualification, home_building_id) VALUES (?, ?, ?, ?)",
                    homeB, "Test, Person", "PFLEGEHILFSKRAFT", buildingOfA))
                    .isInstanceOf(DataIntegrityViolationException.class);
        });
    }

    @Test
    void onlyOneEntryPerEmployeeAndDayInAPlan() {
        admin.inRollback(jdbc -> {
            UUID home = insertHome(jdbc, "Haus A");
            UUID employee = jdbc.queryForObject(
                    "INSERT INTO employee (home_id, name, qualification) VALUES (?, 'Test, Person', 'AZUBI') RETURNING id",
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
    void rejectsUnknownQualification() {
        admin.inRollback(jdbc -> {
            UUID home = insertHome(jdbc, "Haus A");

            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO employee (home_id, name, qualification) VALUES (?, 'Test, Person', 'ARZT')", home))
                    .isInstanceOf(DataIntegrityViolationException.class);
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

    private static UUID insertHome(JdbcTemplate jdbc, String name) {
        return jdbc.queryForObject("INSERT INTO home (name) VALUES (?) RETURNING id", UUID.class, name);
    }

    private static UUID insertBuilding(JdbcTemplate jdbc, UUID home, String code) {
        return jdbc.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, ?, ?) RETURNING id",
                UUID.class, home, code, code);
    }
}
