package de.dienstplan.employees;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/** "Kann nur" and "lieber" API on a real PostgreSQL with row-level security. Invented test data. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ShiftPreferenceApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000005a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000005a2");
    static final UUID PDL_B = UUID.fromString("e0000000-0000-4000-8000-0000000005b1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;
    UUID anna;
    UUID bert;
    UUID inactive;

    @BeforeEach
    void home() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Wunsch Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Wunsch Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL'), (?, ?, 'PDL')",
                homeA, PDL_A, homeA, WBL_A, homeB, PDL_B);
        anna = employee("Anna Test", true);
        bert = employee("Bert Test", true);
        inactive = employee("Clara Test", false);
        db.update("INSERT INTO preference (home_id, employee_id, type, value, strength, confirmed) VALUES (?, ?, 'ONLY', 'SPAET,FRUEH', 'HARD', false)",
                homeA, bert);
        db.update("INSERT INTO preference (home_id, employee_id, type, value, strength, confirmed) VALUES (?, ?, 'ONLY', 'NACHT', 'HARD', true)",
                homeA, anna);
        db.update("INSERT INTO preference (home_id, employee_id, type, value, strength, confirmed) VALUES (?, ?, 'ONLY', 'NACHT', 'HARD', false)",
                homeA, inactive);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "preference", "employee", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    @Test
    void listsActiveEmployeesWithTheirShiftsInFixedOrder() throws Exception {
        mvc.perform(as(WBL_A, "WBL", get("/api/can-only")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", contains("Anna Test", "Bert Test")))
                .andExpect(jsonPath("$[0].shifts", contains("NACHT")))
                .andExpect(jsonPath("$[0].confirmed").value(true))
                .andExpect(jsonPath("$[1].shifts", contains("FRUEH", "SPAET")))
                .andExpect(jsonPath("$[1].employeeId").value(bert.toString()));
        mvc.perform(as(PDL_A, "PDL", get("/api/can-only?unconfirmed=true")))
                .andExpect(jsonPath("$[*].name", contains("Bert Test")));
        mvc.perform(as(PDL_B, "PDL", get("/api/can-only"))).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void pdlConfirmsOrChangesASuggestion() throws Exception {
        set(bert, "{\"shifts\": [\"SPAET\", \"FRUEH\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shifts", contains("FRUEH", "SPAET")))
                .andExpect(jsonPath("$.confirmed").value(true));
        set(bert, "{\"shifts\": [\"NACHT\"]}").andExpect(jsonPath("$.shifts", contains("NACHT")));
        assertThat(db.queryForObject("SELECT value FROM preference WHERE employee_id = ?", String.class, bert)).isEqualTo("NACHT");
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND entity = 'can_only'", Integer.class, homeA))
                .isEqualTo(2);
    }

    @Test
    void pdlRemovesTheRestriction() throws Exception {
        mvc.perform(as(PDL_A, "PDL", delete("/api/employees/" + anna + "/can-only"))).andExpect(status().isNoContent());
        assertThat(db.queryForObject("SELECT count(*) FROM preference WHERE employee_id = ?", Integer.class, anna)).isZero();
    }

    @Test
    void readableErrors() throws Exception {
        set(bert, "{\"shifts\": []}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Mindestens eine Schicht wählen (oder „Kann nur“ entfernen)"))
                .andExpect(jsonPath("$.errors[0].field").value("shifts"));
        set(bert, "{\"shifts\": [\"MORGEN\"]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("shifts[0]"));
        mvc.perform(as(PDL_B, "PDL", put("/api/employees/" + anna + "/can-only").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shifts\": [\"FRUEH\"]}")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Mitarbeiter nicht gefunden"));
        mvc.perform(as(WBL_A, "WBL", put("/api/employees/" + bert + "/can-only").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shifts\": [\"FRUEH\"]}")))
                .andExpect(status().isForbidden());
    }

    @Test
    void lieberWorksTheSameWayAndIsSeparateFromKannNur() throws Exception {
        mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + anna + "/likes").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shifts\": [\"SPAET\"]}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shifts", contains("SPAET")))
                .andExpect(jsonPath("$.confirmed").value(true));
        mvc.perform(as(WBL_A, "WBL", get("/api/likes")))
                .andExpect(jsonPath("$[*].name", contains("Anna Test")));
        // Anna's "kann nur Nacht" is still there
        mvc.perform(as(PDL_A, "PDL", get("/api/can-only"))).andExpect(jsonPath("$[0].shifts", contains("NACHT")));
        assertThat(db.queryForObject("SELECT strength FROM preference WHERE employee_id = ? AND type = 'LIKES'", String.class, anna))
                .isEqualTo("SOFT");

        mvc.perform(as(PDL_A, "PDL", delete("/api/employees/" + anna + "/likes"))).andExpect(status().isNoContent());
        mvc.perform(as(PDL_A, "PDL", get("/api/likes"))).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(as(WBL_A, "WBL", delete("/api/employees/" + anna + "/likes"))).andExpect(status().isForbidden());
    }

    // ---- helpers ----

    private UUID employee(String name, boolean active) {
        return db.queryForObject("INSERT INTO employee (home_id, name, active_until) VALUES (?, ?, ?) RETURNING id", UUID.class,
                homeA, name, active ? null : java.time.LocalDate.parse("2025-12-31"));
    }

    private ResultActions set(UUID employee, String body) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + employee + "/can-only")
                .contentType(MediaType.APPLICATION_JSON).content(body)));
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
