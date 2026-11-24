package de.dienstplan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Row-level security (V2). Test data is written by the superuser (bypasses RLS) and committed;
 * the checks run as the app user {@code dienstplan_app}, exactly like the backend connects.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RowLevelSecurityTest {

    @Autowired
    AdminDb adminDb;

    JdbcTemplate admin;

    @Autowired
    PostgreSQLContainer postgres;

    UUID homeA;
    UUID homeB;
    UUID employeeA;
    UUID employeeB;

    @BeforeEach
    void twoHomesWithOneEmployeeEach() {
        admin = adminDb.jdbc();
        homeA = admin.queryForObject("INSERT INTO home (name) VALUES ('RLS Haus A') RETURNING id", UUID.class);
        homeB = admin.queryForObject("INSERT INTO home (name) VALUES ('RLS Haus B') RETURNING id", UUID.class);
        employeeA = insertEmployee(homeA, "Anders, Anna");
        employeeB = insertEmployee(homeB, "Berger, Ben");
    }

    @AfterEach
    void cleanUp() {
        admin.update("DELETE FROM audit_log WHERE home_id IN (?, ?)", homeA, homeB);
        admin.update("DELETE FROM employee WHERE home_id IN (?, ?)", homeA, homeB);
        admin.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    @Test
    void appUserIsNoSuperuserAndCannotBypassRls() {
        var role = admin.queryForMap(
                "SELECT rolsuper, rolbypassrls FROM pg_roles WHERE rolname = ?", TestcontainersConfiguration.APP_DB_USER);

        assertThat(role).containsEntry("rolsuper", false).containsEntry("rolbypassrls", false);
    }

    /** Guards future migrations: a new table without RLS fails this test. */
    @Test
    void rlsIsEnabledOnEveryTable() {
        List<String> tablesWithoutRls = admin.queryForList("""
                SELECT c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = 'public' AND c.relkind = 'r'
                  AND c.relname <> 'flyway_schema_history' AND NOT c.relrowsecurity
                """, String.class);

        assertThat(tablesWithoutRls).isEmpty();
    }

    @Test
    void withoutHomeTheAppSeesNothing() throws SQLException {
        try (Connection app = appConnection()) {
            assertThat(names(app, "SELECT name FROM employee")).isEmpty();
            assertThat(names(app, "SELECT name FROM home")).isEmpty();
        }
    }

    @Test
    void eachHomeSeesOnlyItsOwnRows() throws SQLException {
        try (Connection app = appConnection()) {
            setHome(app, homeA);
            assertThat(names(app, "SELECT name FROM employee")).containsExactly("Anders, Anna");
            assertThat(names(app, "SELECT name FROM home")).containsExactly("RLS Haus A");
            app.commit();

            setHome(app, homeB);
            assertThat(names(app, "SELECT name FROM employee")).containsExactly("Berger, Ben");
            app.commit();
        }
    }

    @Test
    void homeIsForgottenAfterTheTransaction() throws SQLException {
        try (Connection app = appConnection()) {
            setHome(app, homeA);
            app.commit();

            assertThat(names(app, "SELECT name FROM employee")).isEmpty();
        }
    }

    @Test
    void cannotInsertRowForAnotherHome() throws SQLException {
        try (Connection app = appConnection()) {
            setHome(app, homeA);

            assertThatThrownBy(() -> execute(app,
                    "INSERT INTO employee (home_id, name, qualification) VALUES ('" + homeB + "', 'Fremd, Fritz', 'AZUBI')"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("row-level security");
        }
    }

    @Test
    void cannotChangeOrDeleteAnotherHomesRows() throws SQLException {
        try (Connection app = appConnection()) {
            setHome(app, homeA);

            assertThat(execute(app, "UPDATE employee SET name = 'Gehackt' WHERE id = '" + employeeB + "'")).isZero();
            assertThat(execute(app, "DELETE FROM employee WHERE id = '" + employeeB + "'")).isZero();
            app.commit();
        }
        assertThat(admin.queryForObject("SELECT name FROM employee WHERE id = ?", String.class, employeeB))
                .isEqualTo("Berger, Ben");
    }

    @Test
    void cannotMoveOwnRowToAnotherHome() throws SQLException {
        try (Connection app = appConnection()) {
            setHome(app, homeA);

            assertThatThrownBy(() -> execute(app,
                    "UPDATE employee SET home_id = '" + homeB + "' WHERE id = '" + employeeA + "'"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("row-level security");
        }
    }

    @Test
    void auditLogIsAppendOnly() throws SQLException {
        try (Connection app = appConnection()) {
            setHome(app, homeA);
            assertThat(execute(app, "INSERT INTO audit_log (home_id, action, entity) VALUES ('" + homeA + "', 'TEST', 'employee')"))
                    .isEqualTo(1);

            assertThatThrownBy(() -> execute(app, "UPDATE audit_log SET action = 'CHANGED'"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
            app.rollback();
        }
    }

    @Test
    void appCannotChangeTheSchemaOrFlywayHistory() throws SQLException {
        try (Connection app = appConnection()) {
            assertThatThrownBy(() -> execute(app, "DROP TABLE employee"))
                    .isInstanceOf(SQLException.class);
            app.rollback();
            assertThatThrownBy(() -> execute(app, "SELECT * FROM flyway_schema_history"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
            app.rollback();
        }
    }

    // ---- helpers ----

    private UUID insertEmployee(UUID home, String name) {
        return admin.queryForObject(
                "INSERT INTO employee (home_id, name, qualification) VALUES (?, ?, 'PFLEGEFACHKRAFT') RETURNING id",
                UUID.class, home, name);
    }

    /** Logs in like the backend: as the app user, one transaction at a time. */
    private Connection appConnection() throws SQLException {
        Connection c = DriverManager.getConnection(postgres.getJdbcUrl(),
                TestcontainersConfiguration.APP_DB_USER, TestcontainersConfiguration.APP_DB_PASSWORD);
        c.setAutoCommit(false);
        return c;
    }

    /** What the backend will do at the start of every transaction (step 1.3). */
    private static void setHome(Connection app, UUID home) throws SQLException {
        try (PreparedStatement ps = app.prepareStatement("SELECT set_config('app.home_id', ?, true)")) {
            ps.setString(1, home.toString());
            ps.execute();
        }
    }

    private static List<String> names(Connection app, String sql) throws SQLException {
        List<String> result = new ArrayList<>();
        try (PreparedStatement ps = app.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(rs.getString(1));
            }
        }
        return result;
    }

    private static int execute(Connection app, String sql) throws SQLException {
        try (PreparedStatement ps = app.prepareStatement(sql)) {
            ps.execute();
            return ps.getUpdateCount();
        }
    }
}
