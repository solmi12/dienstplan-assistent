package de.dienstplan.rulecheck;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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

/** Suggestions from imported months on a real PostgreSQL. People and counts are TEST VALUES; F6 as in the legend. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ImportSuggestionApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000007a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000007a2");
    static final UUID MITARBEITER_A = UUID.fromString("e0000000-0000-4000-8000-0000000007a3");
    static final UUID PDL_B = UUID.fromString("e0000000-0000-4000-8000-0000000007b1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;
    UUID altbau;
    UUID f6;

    @BeforeEach
    void home() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Vorschlag Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Vorschlag Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL'), (?, ?, 'MITARBEITER'), (?, ?, 'PDL')",
                homeA, PDL_A, homeA, WBL_A, homeA, MITARBEITER_A, homeB, PDL_B);
        altbau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau') RETURNING id", UUID.class, homeA);
        f6 = db.queryForObject("""
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, hours, counts_for_care, valid_from)
                VALUES (?, 'F6', 'Frühdienst', 'FRUEH', 'MAIN', '06:15', '13:45', 7.00, true, DATE '2020-01-01') RETURNING id""",
                UUID.class, homeA);
        UUID fiona = employee("Fachkraft, Fiona", "FACHKRAFT");
        UUID fritz = employee("Fachkraft, Fritz", "FACHKRAFT");
        UUID hans = employee("Helfer, Hans", "HELFER");

        // an older February plan (V16 keeps such duplicates as DRAFT): ignored
        UUID old = schedule("2027-02-01", "DRAFT", "2026-11-01 10:00");
        assign(old, fritz, 1, 28);
        // the current February: Fiona every day, Hans every day but the 28th, Fritz once
        UUID feb = schedule("2027-02-01", "CHOSEN", "2026-11-20 10:00");
        assign(feb, fiona, 1, 28);
        assign(feb, hans, 1, 27);
        assign(feb, fritz, 10, 10);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"assignment", "schedule", "rule", "shift_code", "employee", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    @Test
    void staffingSuggestionForTheWholeHome() throws Exception {
        mvc.perform(as(WBL_A, "WBL", get("/api/staffing-requirements/suggestion")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.months", contains("2027-02")))
                .andExpect(jsonPath("$.requirements", hasSize(1)))
                .andExpect(jsonPath("$.requirements[0].buildingId").doesNotExist())
                .andExpect(jsonPath("$.requirements[0].category").value("FRUEH"))
                .andExpect(jsonPath("$.requirements[0].minFachkraft").value(1))
                .andExpect(jsonPath("$.requirements[0].minHelfer").value(0))
                .andExpect(jsonPath("$.requirements[0].idealFachkraft").value(2))
                .andExpect(jsonPath("$.requirements[0].idealHelfer").value(1));
    }

    @Test
    void minShiftsSuggestion() throws Exception {
        // (28 + 27 + 1) / 3 = 18,67 -> 18
        mvc.perform(as(PDL_A, "PDL", get("/api/rule-settings/PREFERENCE_LEARNING/suggestion")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.months", contains("2027-02")))
                .andExpect(jsonPath("$.minShifts").value(18));
    }

    @Test
    void homeWithoutImportsGetsNoSuggestion() throws Exception {
        mvc.perform(as(PDL_B, "PDL", get("/api/staffing-requirements/suggestion")))
                .andExpect(jsonPath("$.months", hasSize(0)))
                .andExpect(jsonPath("$.requirements", hasSize(0)));
        mvc.perform(as(PDL_B, "PDL", get("/api/rule-settings/PREFERENCE_LEARNING/suggestion")))
                .andExpect(jsonPath("$.months", hasSize(0)))
                .andExpect(jsonPath("$.minShifts").doesNotExist());
    }

    @Test
    void mitarbeiterMayNotRead() throws Exception {
        mvc.perform(as(MITARBEITER_A, "MITARBEITER", get("/api/staffing-requirements/suggestion"))).andExpect(status().isForbidden());
        mvc.perform(as(MITARBEITER_A, "MITARBEITER", get("/api/rule-settings/PREFERENCE_LEARNING/suggestion"))).andExpect(status().isForbidden());
    }

    // ---- helpers ----

    private UUID employee(String name, String group) {
        return db.queryForObject("INSERT INTO employee (home_id, name, staff_group, home_building_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, homeA, name, group, altbau);
    }

    private UUID schedule(String month, String status, String createdAt) {
        return db.queryForObject("INSERT INTO schedule (home_id, month, status, created_at) VALUES (?, ?::date, ?, ?::timestamptz) RETURNING id",
                UUID.class, homeA, month, status, createdAt);
    }

    /** F6 on February days {@code from} to {@code to}. */
    private void assign(UUID schedule, UUID employee, int from, int to) {
        for (int d = from; d <= to; d++) {
            db.update("""
                    INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, building_id, source)
                    VALUES (?, ?, ?, ?::date, ?, ?, 'IMPORT')""", homeA, schedule, employee, "2027-02-%02d".formatted(d), f6, altbau);
        }
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
