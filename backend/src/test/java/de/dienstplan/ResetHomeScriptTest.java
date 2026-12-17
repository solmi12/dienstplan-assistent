package de.dienstplan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** dev-tools/reset-home.sql (decision 2026-12-17): one home becomes empty, the other home stays as it was. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ResetHomeScriptTest {

    /** Emptied by the script. */
    static final List<String> RESET = List.of("assignment", "schedule", "month_balance", "template_rule",
            "preference", "contract", "employee_building", "employee", "shift_code", "requirement", "building",
            "rule", "import_layout", "soll_formula");

    /** Kept by the script. */
    static final List<String> KEEP = List.of("app_user", "audit_log");

    @Autowired
    AdminDb adminDb;

    @Autowired
    PostgreSQLContainer postgres;

    JdbcTemplate admin;
    UUID homeA;
    UUID homeB;

    @BeforeEach
    void twoFullHomes() {
        admin = adminDb.jdbc();
        homeA = fullHome("Reset Haus A");
        homeB = fullHome("Reset Haus B");
    }

    @AfterEach
    void cleanUp() throws Exception {
        for (UUID home : List.of(homeA, homeB)) {
            if (home != null) {
                runScript(home);
                admin.update("DELETE FROM audit_log WHERE home_id = ?", home);
                admin.update("DELETE FROM app_user WHERE home_id = ?", home);
                admin.update("DELETE FROM home WHERE id = ?", home);
            }
        }
    }

    @Test
    void resetEmptiesOneHomeAndLeavesTheOtherAsItWas() throws Exception {
        runScript(homeA);

        for (String table : RESET) {
            assertThat(count(table, homeA)).as("home A, " + table).isZero();
            assertThat(count(table, homeB)).as("home B, " + table).isEqualTo(1);
        }
        for (String table : KEEP) {
            assertThat(count(table, homeA)).as("home A keeps " + table).isEqualTo(1);
            assertThat(count(table, homeB)).as("home B, " + table).isEqualTo(1);
        }
        assertThat(admin.queryForObject("SELECT employee_id FROM app_user WHERE home_id = ?", UUID.class, homeA))
                .isNull();
        assertThat(admin.queryForObject("SELECT count(*) FROM home WHERE id = ?", Integer.class, homeA)).isOne();
    }

    @Test
    void unknownHomeChangesNothing() {
        assertThatThrownBy(() -> runScript(UUID.randomUUID())).hasMessageContaining("No home with id");
        for (String table : RESET) {
            assertThat(count(table, homeA)).as(table).isEqualTo(1);
        }
    }

    /** A new table with home_id must be listed in the script (and here), or the reset would miss it. */
    @Test
    void everyTableWithHomeIdIsResetOrKept() {
        Set<String> withHomeId = new HashSet<>(admin.queryForList("""
                SELECT c.table_name FROM information_schema.columns c
                JOIN information_schema.tables t ON t.table_schema = c.table_schema AND t.table_name = c.table_name
                WHERE c.table_schema = 'public' AND c.column_name = 'home_id' AND t.table_type = 'BASE TABLE'
                """, String.class));
        Set<String> listed = new HashSet<>(RESET);
        listed.addAll(KEEP);
        assertThat(withHomeId).containsExactlyInAnyOrderElementsOf(listed);
    }

    private void runScript(UUID home) throws Exception {
        String sql = Files.readString(Path.of("dev-tools/reset-home.sql"));
        try (Connection c = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(),
                postgres.getPassword()); Statement s = c.createStatement()) {
            s.execute("SET dev.reset_home = '" + home + "'");
            try {
                s.execute(sql);
            } catch (Exception e) {
                s.execute("ROLLBACK");
                throw e;
            }
        }
    }

    private int count(String table, UUID home) {
        return admin.queryForObject("SELECT count(*) FROM " + table + " WHERE home_id = ?", Integer.class, home);
    }

    /** One row in every table with home_id (fake data). */
    private UUID fullHome(String name) {
        UUID home = admin.queryForObject("INSERT INTO home (name) VALUES (?) RETURNING id", UUID.class, name);
        UUID building = admin.queryForObject(
                "INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau') RETURNING id", UUID.class, home);
        UUID employee = admin.queryForObject(
                "INSERT INTO employee (home_id, name, staff_group, home_building_id) VALUES (?, 'Test, Tina', "
                        + "'FACHKRAFT', ?) RETURNING id", UUID.class, home, building);
        admin.update("INSERT INTO employee_building (home_id, employee_id, building_id) VALUES (?, ?, ?)",
                home, employee, building);
        admin.update("INSERT INTO contract (home_id, employee_id, name, period, hours, valid_from) "
                + "VALUES (?, ?, 'Test', 'WOCHE', 20, DATE '2026-01-01')", home, employee);
        admin.update("INSERT INTO preference (home_id, employee_id, type, value, strength) "
                + "VALUES (?, ?, 'LIKES', 'FRUEH', 'SOFT')", home, employee);
        admin.update("INSERT INTO template_rule (home_id, series_id, template, strength, valid_from, employee_id) "
                + "VALUES (?, gen_random_uuid(), 'MAX_DAYS_IN_ROW', 'HARD', DATE '2026-01-01', ?)", home, employee);
        admin.update("INSERT INTO month_balance (home_id, employee_id, month, soll_hours, ist_hours, saldo) "
                + "VALUES (?, ?, DATE '2026-01-01', 1, 1, 0)", home, employee);
        UUID code = admin.queryForObject("INSERT INTO shift_code (home_id, code, label, category, kind, valid_from) "
                + "VALUES (?, 'T1', 'Test', 'FRUEH', 'MAIN', DATE '2026-01-01') RETURNING id", UUID.class, home);
        UUID schedule = admin.queryForObject("INSERT INTO schedule (home_id, month, status) "
                + "VALUES (?, DATE '2026-01-01', 'DRAFT') RETURNING id", UUID.class, home);
        admin.update("INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, source) "
                + "VALUES (?, ?, ?, DATE '2026-01-05', ?, 'IMPORT')", home, schedule, employee, code);
        admin.update("INSERT INTO requirement (home_id, building_id, category, min_fachkraft, valid_from) "
                + "VALUES (?, ?, 'FRUEH', 1, DATE '2026-01-01')", home, building);
        admin.update("INSERT INTO rule (home_id, type, strength, valid_from) "
                + "VALUES (?, 'TEST', 'HARD', DATE '2026-01-01')", home);
        admin.update("INSERT INTO import_layout (home_id, name, layout) VALUES (?, 'Test', '{}')", home);
        admin.update("INSERT INTO soll_formula (home_id, period, formula, valid_from) "
                + "VALUES (?, 'WOCHE', 'TEST', DATE '2026-01-01')", home);
        UUID user = admin.queryForObject("INSERT INTO app_user (home_id, keycloak_id, role, employee_id) "
                + "VALUES (?, gen_random_uuid(), 'PDL', ?) RETURNING id", UUID.class, home, employee);
        admin.update("INSERT INTO audit_log (home_id, user_id, action, entity) VALUES (?, ?, 'TEST', 'test')",
                home, user);
        return home;
    }
}
