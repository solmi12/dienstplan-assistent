package de.dienstplan.buildings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

/** Station API on a real PostgreSQL with row-level security. Homes and stations are invented test data. */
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
    UUID altbauA;
    UUID neubauA;
    UUID altbauB;

    @BeforeEach
    void twoHomes() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Station Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Station Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL'), (?, ?, 'MITARBEITER')",
                homeA, PDL_A, homeA, WBL_A, homeA, MITARBEITER_A);
        neubauA = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'NB', 'Neubau A') RETURNING id",
                UUID.class, homeA);
        altbauA = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau A') RETURNING id",
                UUID.class, homeA);
        altbauB = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau B') RETURNING id",
                UUID.class, homeB);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "requirement", "employee", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    // ---- reading ----

    @Test
    void pdlSeesOnlyOwnStationsSortedByCode() throws Exception {
        mvc.perform(as(PDL_A, "PDL", get("/api/buildings")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].code", contains("AB", "NB")))
                .andExpect(jsonPath("$[*].name", contains("Altbau A", "Neubau A")))
                .andExpect(jsonPath("$[1].id").value(neubauA.toString()))
                .andExpect(jsonPath("$[0].active").value(true));
    }

    @Test
    void stationWithoutNumbersShowsStaffingMissing() throws Exception {
        db.update("INSERT INTO requirement (home_id, building_id, category, min_fachkraft, min_helfer, valid_from) VALUES (?, ?, 'FRUEH', 1, 2, DATE '2000-01-01')",
                homeA, altbauA);
        mvc.perform(as(PDL_A, "PDL", get("/api/buildings")))
                .andExpect(jsonPath("$[0].staffingMissing").value(false))
                .andExpect(jsonPath("$[1].staffingMissing").value(true));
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

    // ---- changing ----

    @Test
    void pdlAddsAStation() throws Exception {
        create("{\"code\":\"S3\",\"name\":\"Station 3\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("S3"))
                .andExpect(jsonPath("$.name").value("Station 3"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.staffingMissing").value(true));
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND entity = 'building' AND action = 'CREATE'",
                Integer.class, homeA)).isEqualTo(1);
    }

    @Test
    void sameCodeTwiceIsRefusedButAnotherHomeMayUseIt() throws Exception {
        create("{\"code\":\"ab\",\"name\":\"Noch ein Altbau\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Kürzel ab gibt es schon"));
        // home B has AB too; home A may still add NB2
        create("{\"code\":\"NB2\",\"name\":\"Neubau 2\"}").andExpect(status().isCreated());
    }

    @Test
    void pdlRenamesAStation() throws Exception {
        mvc.perform(as(PDL_A, "PDL", put("/api/buildings/" + altbauA).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"AB\",\"name\":\"Wohnbereich Altbau\"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Wohnbereich Altbau"));
        mvc.perform(as(PDL_A, "PDL", put("/api/buildings/" + altbauA).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"NB\",\"name\":\"Altbau\"}")))
                .andExpect(status().isConflict());
    }

    @Test
    void deactivatedStationIsHiddenUnlessAskedAndCanComeBack() throws Exception {
        mvc.perform(as(PDL_A, "PDL", post("/api/buildings/" + neubauA + "/deactivate")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        mvc.perform(as(PDL_A, "PDL", get("/api/buildings"))).andExpect(jsonPath("$[*].code", contains("AB")));
        mvc.perform(as(PDL_A, "PDL", get("/api/buildings").param("includeInactive", "true")))
                .andExpect(jsonPath("$[*].code", contains("AB", "NB")));
        mvc.perform(as(PDL_A, "PDL", post("/api/buildings/" + neubauA + "/activate")))
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void lastActiveStationStays() throws Exception {
        mvc.perform(as(PDL_A, "PDL", post("/api/buildings/" + neubauA + "/deactivate"))).andExpect(status().isOk());
        mvc.perform(as(PDL_A, "PDL", post("/api/buildings/" + altbauA + "/deactivate")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Das ist die letzte aktive Station. Jedes Haus braucht mindestens eine."));
    }

    @Test
    void homeStationOfActiveEmployeesStays() throws Exception {
        db.update("INSERT INTO employee (home_id, name, home_building_id) VALUES (?, 'Test, Tina', ?)", homeA, neubauA);
        mvc.perform(as(PDL_A, "PDL", post("/api/buildings/" + neubauA + "/deactivate")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(
                        "1 aktive Person hat Neubau A als Stammstation. Bitte zuerst die Stammstation ändern."));
    }

    @Test
    void badInputIsNamed() throws Exception {
        create("{\"code\":\"A B\",\"name\":\"\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", contains("code", "name")));
    }

    @Test
    void otherHomesStationIsNotFound() throws Exception {
        mvc.perform(as(PDL_A, "PDL", post("/api/buildings/" + altbauB + "/deactivate")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Station nicht gefunden"));
    }

    @Test
    void onlyPdlMayChange() throws Exception {
        mvc.perform(as(WBL_A, "WBL", post("/api/buildings").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"S3\",\"name\":\"Station 3\"}")))
                .andExpect(status().isForbidden());
    }

    // ---- helpers ----

    private ResultActions create(String body) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", post("/api/buildings").contentType(MediaType.APPLICATION_JSON).content(body)));
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
