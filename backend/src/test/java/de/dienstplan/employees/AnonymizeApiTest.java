package de.dienstplan.employees;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/** "Anonymisieren" (GDPR Art. 17, V21) on a real PostgreSQL as the row-level-security user. Invented test data. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AnonymizeApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000002a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000002a2");
    static final UUID MIT_A = UUID.fromString("e0000000-0000-4000-8000-0000000002a3");
    static final UUID PDL_B = UUID.fromString("e0000000-0000-4000-8000-0000000002b1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;
    UUID left;
    UUID stillHere;

    @BeforeEach
    void homeWithLeaver() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Anonym Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Anonym Haus B') RETURNING id", UUID.class);
        LocalDate yesterday = LocalDate.now().minusDays(1);
        left = db.queryForObject("""
                INSERT INTO employee (home_id, name, title, staff_group, active_from, active_until)
                VALUES (?, 'Lüdke, Lea', 'Altenpflegerin', 'FACHKRAFT', DATE '2025-01-01', ?) RETURNING id""",
                UUID.class, homeA, yesterday);
        stillHere = db.queryForObject("""
                INSERT INTO employee (home_id, name, staff_group, active_from) VALUES (?, 'Berg, Bert', 'HELFER', DATE '2025-01-01')
                RETURNING id""", UUID.class, homeA);
        db.update("""
                INSERT INTO app_user (home_id, keycloak_id, role, employee_id)
                VALUES (?, ?, 'PDL', NULL), (?, ?, 'WBL', NULL), (?, ?, 'MITARBEITER', ?), (?, ?, 'PDL', NULL)""",
                homeA, PDL_A, homeA, WBL_A, homeA, MIT_A, left, homeB, PDL_B);
        db.update("INSERT INTO contract (home_id, employee_id, name, hours, period, valid_from) VALUES (?, ?, 'Vollzeit', 40.00, 'WOCHE', DATE '2025-01-01')",
                homeA, left);
        db.update("INSERT INTO preference (home_id, employee_id, type, value, strength, confirmed) VALUES (?, ?, 'LIKES', 'SPAET', 'SOFT', true)",
                homeA, left);
        db.update("""
                INSERT INTO template_rule (home_id, series_id, template, employee_id, params, strength, valid_from)
                VALUES (?, gen_random_uuid(), 'MAX_DAYS_IN_ROW', ?, '{"count": 5}', 'HARD', DATE '2025-01-01')""", homeA, left);
        UUID code = db.queryForObject("""
                INSERT INTO shift_code (home_id, code, label, category, kind, valid_from)
                VALUES (?, 'F1', 'Frühdienst', 'FRUEH', 'MAIN', DATE '2025-01-01') RETURNING id""", UUID.class, homeA);
        UUID plan = db.queryForObject("INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2025-03-01', 'CHOSEN') RETURNING id",
                UUID.class, homeA);
        db.update("INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, source) VALUES (?, ?, ?, DATE '2025-03-03', ?, 'IMPORT')",
                homeA, plan, left, code);
        db.update("""
                INSERT INTO audit_log (home_id, action, entity, entity_id, before, after) VALUES
                (?, 'CREATE', 'employee', ?, NULL, '{"name": "Lüdke, Lea", "title": "Altenpflegerin"}'),
                (?, 'IMPORT', 'schedule', ?, NULL,
                 '{"created": {"employees": [{"id": "%s", "name": "Lüdke, Lea"}, {"name": "Lüdke, Lea-Marie"}]}}'),
                (?, 'CREATE', 'employee', ?, NULL, '{"name": "Lüdke, Lea"}')""".formatted(left),
                homeA, left, homeA, plan, homeB, UUID.randomUUID());
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "assignment", "schedule", "shift_code", "template_rule", "preference",
                "contract", "app_user", "employee"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    @Test
    void removesNameAndWishesButKeepsTheWorkingTimeRecords() throws Exception {
        mvc.perform(as(PDL_A, "PDL", post("/api/employees/{id}/anonymize", left)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Anonym 1"))
                .andExpect(jsonPath("$.title").doesNotExist())
                .andExpect(jsonPath("$.anonymized").value(true))
                .andExpect(jsonPath("$.group").value("FACHKRAFT"))
                .andExpect(jsonPath("$.contract.hours").value("40.00"));   // hours stay for old months

        assertThat(count("SELECT count(*) FROM preference WHERE employee_id = ?", left)).isZero();
        assertThat(count("SELECT count(*) FROM template_rule WHERE employee_id = ?", left)).isZero();
        assertThat(count("SELECT count(*) FROM app_user WHERE employee_id = ?", left)).isZero();
        assertThat(count("SELECT count(*) FROM app_user WHERE keycloak_id = ?", MIT_A)).isOne();
        assertThat(count("SELECT count(*) FROM assignment WHERE employee_id = ?", left)).isOne();
        assertThat(count("SELECT count(*) FROM contract WHERE employee_id = ?", left)).isOne();
        // the name is gone from the home's change log; a longer name that only starts the same stays
        assertThat(count("SELECT count(*) FROM audit_log WHERE home_id = ? AND (before::text LIKE '%Lüdke, Lea\"%' OR after::text LIKE '%Lüdke, Lea\"%')", homeA))
                .isZero();
        assertThat(count("SELECT count(*) FROM audit_log WHERE home_id = ? AND after::text LIKE '%Lüdke, Lea-Marie%'", homeA)).isOne();
        assertThat(count("SELECT count(*) FROM audit_log WHERE home_id = ? AND after::text LIKE '%Altenpflegerin%'", homeA)).isZero();
        assertThat(count("SELECT count(*) FROM audit_log WHERE home_id = ? AND action = 'ANONYMIZE' AND entity_id = ?", homeA, left))
                .isOne();
        // another home's log is not touched
        assertThat(count("SELECT count(*) FROM audit_log WHERE home_id = ? AND after::text LIKE '%Lüdke, Lea%'", homeB)).isOne();
    }

    @Test
    void anAnonymousPersonCannotBeChangedOrAnonymizedAgain() throws Exception {
        mvc.perform(as(PDL_A, "PDL", post("/api/employees/{id}/anonymize", left))).andExpect(status().isOk());

        mvc.perform(as(PDL_A, "PDL", post("/api/employees/{id}/anonymize", left))).andExpect(status().isConflict());
        mvc.perform(as(PDL_A, "PDL", put("/api/employees/{id}", left).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Lüdke, Lea\",\"group\":\"FACHKRAFT\"}")))
                .andExpect(status().isConflict());
        mvc.perform(as(PDL_A, "PDL", post("/api/employees/{id}/activate", left))).andExpect(status().isConflict());
        assertThat(db.queryForObject("SELECT name FROM employee WHERE id = ?", String.class, left)).isEqualTo("Anonym 1");
    }

    @Test
    void numbersGoOnPerHome() throws Exception {
        mvc.perform(as(PDL_A, "PDL", post("/api/employees/{id}/anonymize", left))).andExpect(status().isOk());
        db.update("UPDATE employee SET active_until = ? WHERE id = ?", LocalDate.now().minusDays(1), stillHere);
        mvc.perform(as(PDL_A, "PDL", post("/api/employees/{id}/anonymize", stillHere)))
                .andExpect(jsonPath("$.name").value("Anonym 2"));
    }

    @Test
    void onlyForPeopleWhoHaveLeft() throws Exception {
        mvc.perform(as(PDL_A, "PDL", post("/api/employees/{id}/anonymize", stillHere)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Aktiv bis")));
        db.update("UPDATE employee SET active_until = CURRENT_DATE WHERE id = ?", stillHere);   // leaves today: not yet
        mvc.perform(as(PDL_A, "PDL", post("/api/employees/{id}/anonymize", stillHere))).andExpect(status().isConflict());
        assertThat(db.queryForObject("SELECT name FROM employee WHERE id = ?", String.class, stillHere)).isEqualTo("Berg, Bert");
    }

    @Test
    void onlyThePdlOfTheOwnHome() throws Exception {
        mvc.perform(as(WBL_A, "WBL", post("/api/employees/{id}/anonymize", left))).andExpect(status().isForbidden());
        mvc.perform(as(PDL_B, "PDL", post("/api/employees/{id}/anonymize", left))).andExpect(status().isNotFound());
        assertThat(db.queryForObject("SELECT name FROM employee WHERE id = ?", String.class, left)).isEqualTo("Lüdke, Lea");
    }

    private int count(String sql, Object... args) {
        return db.queryForObject(sql, Integer.class, args);
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
