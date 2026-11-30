package de.dienstplan;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * V17 turns the old "active" flag into "Aktiv ab"/"Aktiv bis" (user decision 2026-11-30). Its own database:
 * migrated to V16, filled with people as they were before, then V17. Invented people.
 */
class V17ActiveDatesMigrationTest {

    static PostgreSQLContainer postgres;
    static JdbcTemplate db;
    static final LocalDate TODAY = LocalDate.now();

    static UUID withContract;
    static UUID earlyEntry;
    static UUID nothing;
    static UUID deactivatedWithLaterEntry;
    static UUID inactiveWithoutAudit;
    static UUID deactivatedWithFutureEntry;

    @BeforeAll
    static void migrateOldData() {
        postgres = new PostgreSQLContainer(DockerImageName.parse("postgres:16"));
        postgres.start();
        db = new JdbcTemplate(new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
        flyway("16").migrate();

        UUID home = db.queryForObject("INSERT INTO home (name) VALUES ('V17 Haus') RETURNING id", UUID.class);
        UUID code = db.queryForObject("""
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, hours, valid_from)
                VALUES (?, 'F6', 'Test Früh', 'FRUEH', 'MAIN', '06:00', '13:00', 6.5, DATE '2000-01-01') RETURNING id""", UUID.class, home);
        UUID schedule = db.queryForObject("INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2026-06-01', 'CHOSEN') RETURNING id",
                UUID.class, home);
        UUID future = db.queryForObject("INSERT INTO schedule (home_id, month, status) VALUES (?, ?, 'PLANNING') RETURNING id",
                UUID.class, home, TODAY.plusMonths(2).withDayOfMonth(1));

        withContract = employee(home, "Vertrag, Vera", true);
        db.update("INSERT INTO contract (home_id, employee_id, name, hours, period, valid_from) VALUES (?, ?, 'Vollzeit', 38.5, 'WOCHE', DATE '2026-01-01')",
                home, withContract);

        earlyEntry = employee(home, "Früh, Frieda", true);
        audit(home, earlyEntry, "CREATE", "2026-11-20");
        entry(home, schedule, earlyEntry, code, "2026-06-05");

        nothing = employee(home, "Nichts, Nora", true);

        deactivatedWithLaterEntry = employee(home, "Weg, Walter", false);
        audit(home, deactivatedWithLaterEntry, "DEACTIVATE", "2026-06-15");
        entry(home, schedule, deactivatedWithLaterEntry, code, "2026-06-20");

        inactiveWithoutAudit = employee(home, "Still, Stefan", false);

        deactivatedWithFutureEntry = employee(home, "Zukunft, Zora", false);
        audit(home, deactivatedWithFutureEntry, "DEACTIVATE", "2026-06-15");
        entry(home, future, deactivatedWithFutureEntry, code, TODAY.plusMonths(2).withDayOfMonth(3).toString());

        flyway("17").migrate();
    }

    @AfterAll
    static void stop() {
        postgres.stop();
    }

    @Test
    void activeFromIsTheFirstContractElseTheCreationDateMovedBackToTheFirstEntry() {
        assertThat(dates(withContract)).isEqualTo(pair("2026-01-01", null));
        assertThat(dates(earlyEntry)).isEqualTo(pair("2026-06-05", null));
        assertThat(dates(nothing)).isEqualTo(pair("2000-01-01", null));
    }

    @Test
    void inactivePeopleEndTheDayBeforeTheyWereDeactivatedButNotBeforeTheirLastPastEntry() {
        assertThat(dates(deactivatedWithLaterEntry)).isEqualTo(pair("2000-01-01", "2026-06-20"));
        assertThat(dates(inactiveWithoutAudit)).isEqualTo(pair("2000-01-01", TODAY.minusDays(1).toString()));
        // an entry after today would make the person active again: it is left outside the dates
        assertThat(dates(deactivatedWithFutureEntry)).isEqualTo(pair("2000-01-01", "2026-06-14"));
    }

    @Test
    void theOldFlagIsGone() {
        assertThat(db.queryForObject("""
                SELECT count(*) FROM information_schema.columns WHERE table_name = 'employee' AND column_name = 'active'""",
                Integer.class)).isZero();
    }

    // ---- helpers ----

    private static Flyway flyway(String target) {
        return Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .placeholders(Map.of("app_db_user", "dienstplan_app", "app_db_password", "test-app-password"))
                .target(target)
                .load();
    }

    private static UUID employee(UUID home, String name, boolean active) {
        return db.queryForObject("INSERT INTO employee (home_id, name, active) VALUES (?, ?, ?) RETURNING id", UUID.class, home, name, active);
    }

    private static void audit(UUID home, UUID employee, String action, String day) {
        db.update("INSERT INTO audit_log (home_id, action, entity, entity_id, at) VALUES (?, ?, 'employee', ?, ?::date + TIME '10:00')",
                home, action, employee, day);
    }

    private static void entry(UUID home, UUID schedule, UUID employee, UUID code, String day) {
        db.update("INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, source) VALUES (?, ?, ?, ?::date, ?, 'IMPORT')",
                home, schedule, employee, day, code);
    }

    private static Map<String, Object> dates(UUID employee) {
        return db.queryForMap("SELECT active_from::text AS from, active_until::text AS until FROM employee WHERE id = ?", employee);
    }

    private static Map<String, Object> pair(String from, String until) {
        Map<String, Object> m = new java.util.HashMap<>();
        m.put("from", from);
        m.put("until", until);
        return m;
    }
}
