package de.dienstplan.logins;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/** Logins of a home and "Plan bearbeiten" (V22) on a real PostgreSQL as the row-level-security user. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class LoginApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000003a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000003a2");
    static final UUID MIT_A = UUID.fromString("e0000000-0000-4000-8000-0000000003a3");
    static final UUID PDL_B = UUID.fromString("e0000000-0000-4000-8000-0000000003b1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;

    @BeforeEach
    void logins() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Login Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Login Haus B') RETURNING id", UUID.class);
        db.update("""
                INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL'), (?, ?, 'MITARBEITER'),
                (?, ?, 'PDL')""", homeA, PDL_A, homeA, WBL_A, homeA, MIT_A, homeB, PDL_B);
    }

    @AfterEach
    void cleanUp() {
        db.update("DELETE FROM audit_log WHERE home_id IN (?, ?)", homeA, homeB);
        db.update("DELETE FROM app_user WHERE home_id IN (?, ?)", homeA, homeB);
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    @Test
    void namesComeFromTheLoginAndThePdlSeesTheHomesLogins() throws Exception {
        mvc.perform(get("/api/me").with(jwt().jwt(j -> j.subject(WBL_A.toString()).claim("name", "Weber, Wanda"))
                        .authorities(new SimpleGrantedAuthority("ROLE_WBL"))))
                .andExpect(jsonPath("$.canEditPlan").value(false));

        mvc.perform(as(PDL_A, "PDL", get("/api/logins")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].role", contains("PDL", "WBL", "MITARBEITER")))
                .andExpect(jsonPath("$[1].displayName").value("Weber, Wanda"))
                .andExpect(jsonPath("$[2].displayName").doesNotExist())
                .andExpect(jsonPath("$[0].own").value(true))
                .andExpect(jsonPath("$[1].canEditPlan").value(false));
    }

    @Test
    void pdlGivesAndTakesPlanEditingForWblOnly() throws Exception {
        UUID wbl = idOf(WBL_A);
        permission(wbl, true).andExpect(status().isOk()).andExpect(jsonPath("$.canEditPlan").value(true));
        mvc.perform(get("/api/me").with(jwt().jwt(j -> j.subject(WBL_A.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_WBL"))))
                .andExpect(jsonPath("$.canEditPlan").value(true));
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND entity = 'app_user' AND entity_id = ?",
                Integer.class, homeA, wbl)).isOne();
        permission(wbl, false).andExpect(jsonPath("$.canEditPlan").value(false));

        permission(idOf(MIT_A), true).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("canEditPlan"));
        permission(idOf(PDL_A), true).andExpect(status().isBadRequest());
    }

    @Test
    void onlyThePdlOfTheOwnHome() throws Exception {
        mvc.perform(as(WBL_A, "WBL", get("/api/logins"))).andExpect(status().isForbidden());
        mvc.perform(as(PDL_B, "PDL", put("/api/logins/{id}/plan-permission", idOf(WBL_A))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"canEditPlan\":true}")))
                .andExpect(status().isNotFound());
        mvc.perform(as(PDL_B, "PDL", get("/api/logins"))).andExpect(jsonPath("$[*].role", contains("PDL")));
    }

    private org.springframework.test.web.servlet.ResultActions permission(UUID id, boolean value) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", put("/api/logins/{id}/plan-permission", id)
                .contentType(MediaType.APPLICATION_JSON).content("{\"canEditPlan\":" + value + "}")));
    }

    private UUID idOf(UUID keycloakId) {
        return db.queryForObject("SELECT id FROM app_user WHERE keycloak_id = ?", UUID.class, keycloakId);
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
