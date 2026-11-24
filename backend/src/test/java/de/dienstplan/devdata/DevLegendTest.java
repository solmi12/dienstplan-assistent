package de.dienstplan.devdata;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/**
 * The dev home's legend (db/devdata) must match the fake-data generator's legend, so the fake
 * MediFox Excel file and the dev database use the same codes (needed by the importer, M3).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class DevLegendTest {

    @Autowired
    AdminDb admin;

    @Test
    void devDatabaseLegendMatchesFakeLegend() {
        admin.inRollback(jdbc -> {
            Connection connection = DataSourceUtils.getConnection(jdbc.getDataSource());
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/devdata/R__dev_home.sql"));
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/devdata/R__dev_shift_codes.sql"));

            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT code, label, category, start_time::text AS start, end_time::text AS end, break_min,
                           hours, counts_for_care, locked, allowed_qualifications::text AS allowed
                    FROM shift_code WHERE home_id = 'a0000000-0000-4000-8000-000000000001' ORDER BY code""");

            assertThat(rows).extracting(r -> r.get("code"))
                    .containsExactlyInAnyOrderElementsOf(FakeLegend.ALL.stream().map(ShiftCode::code).toList());
            for (ShiftCode fake : FakeLegend.ALL) {
                Map<String, Object> db = rows.stream().filter(r -> r.get("code").equals(fake.code())).findFirst().orElseThrow();
                assertThat(db.get("label")).as(fake.code()).isEqualTo(fake.label());
                assertThat(db.get("category")).as(fake.code()).isEqualTo(fake.category().name());
                assertThat(db.get("start")).as(fake.code()).isEqualTo(fake.hasTimes() ? fake.start() + ":00" : null);
                assertThat(db.get("end")).as(fake.code()).isEqualTo(fake.hasTimes() ? fake.end() + ":00" : null);
                assertThat(db.get("break_min")).as(fake.code()).isEqualTo(fake.breakMinutes());
                assertThat(db.get("hours")).as(fake.code()).isEqualTo(
                        fake.hours() == null ? null : BigDecimal.valueOf(fake.hours()).setScale(2));
                assertThat(db.get("counts_for_care")).as(fake.code()).isEqualTo(fake.countsForCare());
                assertThat(db.get("locked")).as(fake.code()).isEqualTo(fake.fixedEntry());
                if (fake.fachkraftOnly()) {
                    assertThat(db.get("allowed")).as(fake.code()).isEqualTo("{FACHKRAFT}");
                }
            }
        });
    }
}
