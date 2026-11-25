package de.dienstplan.buildings;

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

/** Building API on a real PostgreSQL with row-level security. Homes and buildings are invented test data. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class BuildingApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000001a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000001a2");
    static final UUID MITARBEITER_A = UUID.fromString("e0000000-0000-4000-8000-0000000001a3");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;
    UUID neubauA;

    @BeforeEach
    void twoHomes() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Gebäude Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Gebäude Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL'), (?, ?, 'MITARBEITER')",
                homeA, PDL_A, homeA, WBL_A, homeA, MITARBEITER_A);
        neubauA = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'NB', 'Neubau A') RETURNING id",
                UUID.class, homeA);
        db.update("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau A')", homeA);
        db.update("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau B')", homeB);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    @Test
    void pdlSeesOnlyOwnBuildingsSortedByCode() throws Exception {
        mvc.perform(as(PDL_A, "PDL", get("/api/buildings")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].code", contains("AB", "NB")))
                .andExpect(jsonPath("$[*].name", contains("Altbau A", "Neubau A")))
                .andExpect(jsonPath("$[1].id").value(neubauA.toString()));
    }

    @Test
    void wblMayReadButMitarbeiterMayNot() throws Exception {
        mvc.perform(as(WBL_A, "WBL", get("/api/buildings"))).andExpect(status().isOk());
        mvc.perform(as(MITARBEITER_A, "MITARBEITER", get("/api/buildings"))).andExpect(status().isForbidden());
    }

    @Test
    void notLoggedInIsRejected() throws Exception {
        mvc.perform(get("/api/buildings")).andExpect(status().isUnauthorized());
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
