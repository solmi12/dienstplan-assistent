package db.devdata;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import de.dienstplan.AdminDb;
import de.dienstplan.DienstplanBackendApplication;
import de.dienstplan.TestcontainersConfiguration;

/** The dev seed loads docs/shift-codes.csv exactly as written. Runs on a real PostgreSQL, rolled back. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(classes = DienstplanBackendApplication.class) // test lives outside de.dienstplan
class LegendCsvTest {

    static final UUID HOME = R__dev_legend.DEV_HOME;
    static final LocalDate FROM = R__dev_legend.VALID_FROM;

    @Autowired
    AdminDb admin;

    /** docs/shift-codes.csv is git-ignored (real legend): without it (CI, clean checkout) these tests are skipped. */
    @org.junit.jupiter.api.BeforeAll
    static void legendPresent() {
        org.junit.jupiter.api.Assumptions.assumeTrue(db.devdata.LegendCsv.available(),
                "docs/shift-codes.csv not present (git-ignored): tests with the real legend skipped");
    }


    @Test
    void csvHasTheExpectedShape() {
        List<LegendCsv.Row> rows = LegendCsv.read();

        assertThat(rows).isNotEmpty();
        assertThat(rows).extracting(LegendCsv.Row::code).doesNotHaveDuplicates();
        assertThat(rows).extracting(LegendCsv.Row::code).contains("F6", "GD", "NFK", "UR", "X");
    }

    @Test
    void onlyConfirmedRowsAreConfirmed() {
        assertThat(new LegendCsv.Row("SKu?", "Spätdienst kurz", "14:30", "20:00", "15", "5.25", "SPAET", "true").confirmed()).isFalse();
        assertThat(new LegendCsv.Row("BDS", "Bettendienst/Service", "08:00", "13:00", "", "5.00", "?", "?").confirmed()).isFalse();
        assertThat(new LegendCsv.Row("F6", "Frühdienst", "06:15", "13:45", "30", "7.00", "FRUEH", "true").confirmed()).isTrue();
    }

    @Test
    void databaseMatchesTheCsvExactly() {
        admin.inRollback(jdbc -> {
            load(jdbc, LegendCsv.read());

            List<Map<String, Object>> db = jdbc.queryForList("""
                    SELECT code, label, category, kind,
                           to_char(start_time, 'HH24:MI') AS start, to_char(end_time, 'HH24:MI') AS end,
                           to_char(start_time_2, 'HH24:MI') AS start2, to_char(end_time_2, 'HH24:MI') AS end2,
                           coalesce(break_min::text, '') AS break, coalesce(hours::text, '') AS hours,
                           counts_for_care, locked, active, allowed_qualifications, building_id, all_buildings
                    FROM shift_code WHERE home_id = ?""", HOME);

            List<LegendCsv.Row> confirmed = LegendCsv.confirmedRows();
            assertThat(db).hasSize(confirmed.size());
            for (LegendCsv.Row row : confirmed) {
                Map<String, Object> r = db.stream().filter(m -> m.get("code").equals(row.code())).findFirst().orElseThrow();
                String times = r.get("start2") == null ? null : r.get("start") + "-" + r.get("end") + "|" + r.get("start2") + "-" + r.get("end2");
                if (times != null) {
                    assertThat(times).as(row.code()).isEqualTo(row.start());
                    assertThat(row.end()).as(row.code()).isEmpty();
                } else {
                    assertThat(r.get("start")).as(row.code()).isEqualTo(row.start());
                    assertThat(r.get("end")).as(row.code()).isEqualTo(row.end());
                }
                assertThat(r.get("label")).as(row.code()).isEqualTo(row.name());
                assertThat(r.get("category")).as(row.code()).isEqualTo(row.category());
                assertThat(r.get("break")).as(row.code() + " pause as written").isEqualTo(row.breakMin());
                assertThat(r.get("hours")).as(row.code() + " hours as written").isEqualTo(row.paidHours());
                assertThat(r.get("counts_for_care")).as(row.code()).isEqualTo(Boolean.parseBoolean(row.countsForCare()));
                assertThat(r.get("active")).as(row.code()).isEqualTo(true);
                assertThat(r.get("allowed_qualifications")).as(row.code() + " to be set by PDL").isNull();
                assertThat(r.get("building_id")).as(row.code() + " to be set by PDL").isNull();
                assertThat(r.get("all_buildings")).as(row.code() + " to be set by PDL").isEqualTo(false);
            }
        });
    }

    @Test
    void fixedEntriesAndMarkersAreFlagged() {
        admin.inRollback(jdbc -> {
            load(jdbc, LegendCsv.read());

            assertThat(flag(jdbc, "UR", "locked")).isTrue();      // ABWESEND
            assertThat(flag(jdbc, "SAF", "locked")).isTrue();     // SCHULE
            assertThat(flag(jdbc, "F6", "locked")).isFalse();
            // Wunschfrei = fixed whole-day entry like Urlaub (user decision 2026-11-27); X stays a plain marker
            assertThat(flag(jdbc, "WF", "locked")).isTrue();
            assertThat(flag(jdbc, "WF", "blocks_day")).isTrue();
            assertThat(flag(jdbc, "X", "locked")).isFalse();
            assertThat(flag(jdbc, "X", "blocks_day")).isFalse();
            assertThat(flag(jdbc, "FW", "blocks_day")).isFalse();
            assertThat(jdbc.queryForObject("SELECT kind FROM shift_code WHERE home_id = ? AND code = 'X'", String.class, HOME))
                    .isEqualTo("MARKER");
        });
    }

    @Test
    void unconfirmedRowsAreNotLoaded() {
        admin.inRollback(jdbc -> {
            List<LegendCsv.Row> rows = new ArrayList<>(LegendCsv.read());
            rows.add(new LegendCsv.Row("ZZ?", "Test row, not confirmed", "08:00", "12:00", "", "4.00", "MARKER", "false"));
            load(jdbc, rows);

            assertThat(jdbc.queryForObject("SELECT count(*) FROM shift_code WHERE home_id = ? AND code LIKE 'ZZ%'",
                    Integer.class, HOME)).isZero();
        });
    }

    @Test
    void codeRemovedFromTheCsvIsRetiredNotDeleted() {
        admin.inRollback(jdbc -> {
            List<LegendCsv.Row> rows = LegendCsv.read();
            load(jdbc, rows);
            load(jdbc, rows.stream().filter(r -> !r.code().equals("F3")).toList());

            assertThat(flag(jdbc, "F3", "active")).as("F3 kept, but retired").isFalse();
            assertThat(flag(jdbc, "F6", "active")).isTrue();
        });
    }

    @Test
    void reloadingKeepsWhatThePdlHasSet() {
        admin.inRollback(jdbc -> {
            load(jdbc, LegendCsv.read());
            jdbc.update("UPDATE shift_code SET allowed_qualifications = '{FACHKRAFT}', all_buildings = true "
                    + "WHERE home_id = ? AND code = 'NFK'", HOME);

            load(jdbc, LegendCsv.read());

            assertThat(jdbc.queryForObject("SELECT allowed_qualifications::text FROM shift_code WHERE home_id = ? AND code = 'NFK'",
                    String.class, HOME)).isEqualTo("{FACHKRAFT}");
            assertThat(flag(jdbc, "NFK", "all_buildings")).isTrue();
        });
    }

    private static void load(JdbcTemplate jdbc, List<LegendCsv.Row> rows) {
        Connection c = DataSourceUtils.getConnection(jdbc.getDataSource());
        ScriptUtils.executeSqlScript(c, new ClassPathResource("db/devdata/R__dev_home.sql"));
        try {
            LegendCsv.loadInto(c, HOME, FROM, rows);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean flag(JdbcTemplate jdbc, String code, String column) {
        return jdbc.queryForObject("SELECT " + column + " FROM shift_code WHERE home_id = ? AND code = ?",
                Boolean.class, HOME, code);
    }
}
