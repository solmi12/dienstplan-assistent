package de.dienstplan.planner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/**
 * POST /api/schedules/{month}/generate on a real PostgreSQL. Invented home: three Fachkräfte, Früh needs one
 * Fachkraft a day (TEST VALUE). January 2027 is imported (F6 = the Fachkräfte's Früh code); March 2027 is
 * opened in the app with Urlaub for Anna on 01.03.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class PlannerApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000009a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000009a2");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID altbau;
    UUID anna;
    UUID f6;
    UUID march;

    @BeforeEach
    void setUp() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Planer Haus A') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL')", homeA, PDL_A, homeA, WBL_A);
        altbau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau') RETURNING id", UUID.class, homeA);
        String person = "INSERT INTO employee (home_id, name, staff_group, home_building_id) VALUES (?, ?, 'FACHKRAFT', ?) RETURNING id";
        anna = db.queryForObject(person, UUID.class, homeA, "Test, Anna", altbau);
        UUID berta = db.queryForObject(person, UUID.class, homeA, "Test, Berta", altbau);
        db.queryForObject(person, UUID.class, homeA, "Test, Carla", altbau);
        String code = """
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, hours,
                                        counts_for_care, locked, blocks_day, active, valid_from)
                VALUES (?, ?, ?, ?, 'MAIN', ?::time, ?::time, ?::numeric, ?, ?, ?, true, DATE '2000-01-01') RETURNING id""";
        f6 = db.queryForObject(code, UUID.class, homeA, "F6", "Frühdienst", "FRUEH", "06:15", "13:45", "7.00", true, false, false);
        UUID ur = db.queryForObject(code, UUID.class, homeA, "UR", "Urlaub (GW)", "ABWESEND", "08:00", "08:00", null, false, true, true);
        db.update("""
                INSERT INTO requirement (home_id, building_id, category, min_fachkraft, min_helfer, valid_from)
                VALUES (?, ?, 'FRUEH', 1, 0, DATE '2000-01-01')""", homeA, altbau);

        UUID january = db.queryForObject("INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2027-01-01', 'CHOSEN') RETURNING id",
                UUID.class, homeA);
        db.update("""
                INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, building_id, locked, source)
                VALUES (?, ?, ?, DATE '2027-01-04', ?, ?, false, 'IMPORT')""", homeA, january, berta, f6, altbau);
        march = db.queryForObject("INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2027-03-01', 'PLANNING') RETURNING id",
                UUID.class, homeA);
        db.update("""
                INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, locked, source)
                VALUES (?, ?, ?, DATE '2027-03-01', ?, true, 'MANUAL')""", homeA, march, anna, ur);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "assignment", "schedule", "requirement", "employee", "shift_code", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id = ?", homeA);
        }
        db.update("DELETE FROM home WHERE id = ?", homeA);
    }

    @Test
    void fillsTheMonthAsASuggestionAndLeavesThePlanAlone() throws Exception {
        generate("2027-03")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2027-03"))
                .andExpect(jsonPath("$.status").value("SUGGESTION"))
                .andExpect(jsonPath("$.score.hard").value(0))
                .andExpect(jsonPath("$.score.ask").value(0))
                .andExpect(jsonPath("$.ruleCheck.hardCount").value(0))
                .andExpect(jsonPath("$.openSlots", hasSize(0)))
                .andExpect(jsonPath("$.generated", hasSize(31)))
                .andExpect(jsonPath("$.generated[0].date").value("2027-03-01"))
                .andExpect(jsonPath("$.generated[0].code").value("F6"))
                .andExpect(jsonPath("$.generated[0].shiftCodeId").value(f6.toString()))
                .andExpect(jsonPath("$.generated[0].stationCode").value("AB"))
                .andExpect(jsonPath("$.generated[0].start").value("06:15"))
                .andExpect(jsonPath("$.generated[0].hours").value("7.00"))
                .andExpect(jsonPath("$.generated[0].assignmentId").isNotEmpty())
                // Anna has Urlaub on 01.03.: somebody else
                .andExpect(jsonPath("$.generated[0].name").value(org.hamcrest.Matchers.not("Test, Anna")));

        // the month's plan: still only Anna's Urlaub
        assertThat(db.queryForObject("SELECT count(*) FROM assignment WHERE schedule_id = ?", Integer.class, march)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT status FROM schedule WHERE id = ?", String.class, march)).isEqualTo("PLANNING");
        // the suggestion: a copy of the Urlaub plus 31 new entries
        UUID suggestion = db.queryForObject("SELECT id FROM schedule WHERE home_id = ? AND status = 'SUGGESTION'", UUID.class, homeA);
        assertThat(db.queryForList("SELECT source FROM assignment WHERE schedule_id = ? ORDER BY source", String.class, suggestion))
                .containsOnly("MANUAL", "SOLVER").hasSize(32);
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND action = 'GENERATE'", Integer.class, homeA))
                .isEqualTo(1);

        // again: the old suggestion is replaced
        generate("2027-03").andExpect(status().isOk());
        assertThat(db.queryForObject("SELECT count(*) FROM schedule WHERE home_id = ? AND status = 'SUGGESTION'", Integer.class, homeA))
                .isEqualTo(1);
    }

    @Test
    void monthWithoutPlanOrWithoutImportedCodeIsNamed() throws Exception {
        generate("2027-04").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Für April 2027 gibt es keinen Plan"));
        generate("April").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("month"));

        // the only imported Früh was Berta's: without her group no Fachkraft worked Früh
        db.update("UPDATE employee SET staff_group = NULL WHERE home_id = ? AND name = 'Test, Berta'", homeA);
        generate("2027-03").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Für Früh (Fachkraft) ist kein Dienstcode bekannt – in den importierten "
                        + "Monaten hat keine Fachkraft Früh gearbeitet (1 Person ohne Gruppe: bitte Gruppe festlegen)"));

        db.update("DELETE FROM assignment WHERE home_id = ? AND source = 'IMPORT'", homeA);
        generate("2027-03").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Für Früh (Fachkraft) ist kein Dienstcode bekannt – bitte zuerst einen Monat importieren"));
        assertThat(db.queryForObject("SELECT count(*) FROM schedule WHERE home_id = ? AND status = 'SUGGESTION'", Integer.class, homeA)).isZero();
    }

    @Test
    void onlyThePdlGenerates() throws Exception {
        mvc.perform(as(WBL_A, "WBL", post("/api/schedules/2027-03/generate"))).andExpect(status().isForbidden());
    }

    private ResultActions generate(String month) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", post("/api/schedules/" + month + "/generate")));
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString())).authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
