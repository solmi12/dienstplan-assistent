package de.dienstplan.privacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/** Datenauskunft (GDPR Art. 15) on a real PostgreSQL as the row-level-security user. Invented test data. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class PersonDataApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000001a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000001a2");
    static final UUID PDL_B = UUID.fromString("e0000000-0000-4000-8000-0000000001b1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;
    UUID anna;
    UUID bert;
    UUID fremd;

    @BeforeEach
    void homeWithPlan() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Auskunft Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Auskunft Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL'), (?, ?, 'PDL')",
                homeA, PDL_A, homeA, WBL_A, homeB, PDL_B);
        UUID station = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau') RETURNING id",
                UUID.class, homeA);
        anna = db.queryForObject("""
                INSERT INTO employee (home_id, name, title, staff_group, home_building_id, active_from)
                VALUES (?, 'Anders, Anna', 'Pflegefachkraft', 'FACHKRAFT', ?, DATE '2026-01-01') RETURNING id""",
                UUID.class, homeA, station);
        bert = db.queryForObject("""
                INSERT INTO employee (home_id, name, staff_group, active_from) VALUES (?, 'Berg, Bert', 'HELFER', DATE '2026-01-01')
                RETURNING id""", UUID.class, homeA);
        fremd = db.queryForObject("""
                INSERT INTO employee (home_id, name, staff_group, active_from) VALUES (?, 'Fremd, Fritz', 'HELFER', DATE '2026-01-01')
                RETURNING id""", UUID.class, homeB);
        db.update("INSERT INTO contract (home_id, employee_id, name, hours, period, valid_from) VALUES (?, ?, '30,00 Std./Woche', 30.00, 'WOCHE', DATE '2026-01-01')",
                homeA, anna);
        db.update("INSERT INTO preference (home_id, employee_id, type, value, strength, confirmed) VALUES (?, ?, 'ONLY', 'FRUEH', 'HARD', true)",
                homeA, anna);
        db.update("""
                INSERT INTO template_rule (home_id, series_id, template, employee_id, params, strength, valid_from)
                VALUES (?, gen_random_uuid(), 'MAX_DAYS_IN_ROW', ?, '{"count": 5}', 'HARD', DATE '2026-12-01')""", homeA, anna);
        UUID code = db.queryForObject("""
                INSERT INTO shift_code (home_id, code, label, category, kind, valid_from)
                VALUES (?, 'F1', 'Frühdienst', 'FRUEH', 'MAIN', DATE '2026-01-01') RETURNING id""", UUID.class, homeA);
        UUID plan = db.queryForObject("INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2026-12-01', 'CHOSEN') RETURNING id",
                UUID.class, homeA);
        UUID suggestion = db.queryForObject(
                "INSERT INTO schedule (home_id, month, variant, status) VALUES (?, DATE '2027-01-01', 2, 'SUGGESTION') RETURNING id",
                UUID.class, homeA);
        String entry = "INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, building_id, source) VALUES (?, ?, ?, ?::date, ?, ?, ?)";
        db.update(entry, homeA, plan, anna, "2026-12-03", code, station, "IMPORT");
        db.update(entry, homeA, suggestion, anna, "2027-01-04", code, station, "SOLVER");
        db.update(entry, homeA, plan, bert, "2026-12-03", code, station, "IMPORT");
        db.update("""
                INSERT INTO month_balance (home_id, employee_id, month, soll_hours, saldo_vm, ist_hours, saldo)
                VALUES (?, ?, DATE '2026-12-01', 130.00, 2.50, 128.00, 0.50)""", homeA, anna);
        db.update("""
                INSERT INTO audit_log (home_id, action, entity, entity_id, before, after) VALUES
                (?, 'UPDATE', 'assignment', ?, NULL, '{"employeeId": "%s", "month": "2026-12"}'),
                (?, 'UPDATE', 'employee', ?, NULL, '{"name": "Berg, Bert"}')""".formatted(anna), homeA, plan, homeA, bert);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "assignment", "schedule", "shift_code", "month_balance", "template_rule",
                "preference", "contract", "employee", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    @Test
    void pdlDownloadsEverythingAboutOnePersonAndNothingAboutOthers() throws Exception {
        mvc.perform(as(PDL_A, "PDL", get("/api/employees/{id}/data-export", anna)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("attachment; filename=\"Datenauskunft-")))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.home").value("Auskunft Haus A"))
                .andExpect(jsonPath("$.person.name").value("Anders, Anna"))
                .andExpect(jsonPath("$.person.group").value("FACHKRAFT"))
                .andExpect(jsonPath("$.person.activeFrom").value("2026-01-01"))
                .andExpect(jsonPath("$.person.homeStationCode").value("AB"))
                .andExpect(jsonPath("$.contracts[0].name").value("30,00 Std./Woche"))
                .andExpect(jsonPath("$.contracts[0].validFrom").value("2026-01-01"))
                .andExpect(jsonPath("$.shiftPreferences[0].kind").value("kann nur"))
                .andExpect(jsonPath("$.shiftPreferences[0].shifts").value("FRUEH"))
                .andExpect(jsonPath("$.personalRules[0].params.count").value(5))
                .andExpect(jsonPath("$.planEntries", hasSize(2)))
                .andExpect(jsonPath("$.planEntries[*].plan", contains("Plan", "Vorschlag 2")))
                .andExpect(jsonPath("$.planEntries[0].date").value("2026-12-03"))
                .andExpect(jsonPath("$.planEntries[0].code").value("F1"))
                .andExpect(jsonPath("$.planEntries[0].station").value("AB"))
                .andExpect(jsonPath("$.monthlyBalances[0].month").value("2026-12"))
                .andExpect(jsonPath("$.monthlyBalances[0].saldoVm").value(2.50))
                .andExpect(jsonPath("$.changeLog", hasSize(1)))
                .andExpect(jsonPath("$.changeLog[0].after.month").value("2026-12"));

        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND action = 'EXPORT' AND entity_id = ?",
                Integer.class, homeA, anna)).isEqualTo(1);
    }

    @Test
    void onlyThePdlOfTheOwnHome() throws Exception {
        mvc.perform(as(WBL_A, "WBL", get("/api/employees/{id}/data-export", anna))).andExpect(status().isForbidden());
        mvc.perform(as(PDL_A, "PDL", get("/api/employees/{id}/data-export", fremd))).andExpect(status().isNotFound());
        mvc.perform(as(PDL_B, "PDL", get("/api/employees/{id}/data-export", anna))).andExpect(status().isNotFound());
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
