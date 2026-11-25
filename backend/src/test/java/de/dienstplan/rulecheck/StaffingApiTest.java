package de.dienstplan.rulecheck;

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

/** Staffing API on a real PostgreSQL. Homes, buildings and staffing numbers are invented TEST VALUES. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class StaffingApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000004a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000004a2");
    static final UUID PDL_B = UUID.fromString("e0000000-0000-4000-8000-0000000004b1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;
    UUID altbau;
    UUID neubau;
    UUID buildingOfB;

    @BeforeEach
    void homes() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Besetzung Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Besetzung Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL'), (?, ?, 'PDL')",
                homeA, PDL_A, homeA, WBL_A, homeB, PDL_B);
        neubau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'NB', 'Neubau') RETURNING id", UUID.class, homeA);
        altbau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau') RETURNING id", UUID.class, homeA);
        buildingOfB = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau B') RETURNING id", UUID.class, homeB);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "requirement", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    @Test
    void emptyAtStart() throws Exception {
        mvc.perform(as(PDL_A, "PDL", get("/api/staffing-requirements")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void pdlSavesTheListAndGetsItBackSorted() throws Exception {
        save("""
                [%s, %s, %s, %s]""".formatted(
                line(null, 1, "NACHT", 2, 1),
                line(neubau, 1, "FRUEH", 3, 1),
                line(altbau, 2, "SPAET", 2, 1),
                line(altbau, 2, "FRUEH", 4, 2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(4)));

        mvc.perform(as(WBL_A, "WBL", get("/api/staffing-requirements")))
                .andExpect(status().isOk())
                // Altbau, Neubau, then all buildings; inside by weekday, then Früh, Spät, Nacht, Geteilt
                .andExpect(jsonPath("$[*].buildingId", contains(altbau.toString(), altbau.toString(), neubau.toString(), null)))
                .andExpect(jsonPath("$[*].category", contains("FRUEH", "SPAET", "FRUEH", "NACHT")))
                .andExpect(jsonPath("$[0].weekday").value(2))
                .andExpect(jsonPath("$[0].minTotal").value(4))
                .andExpect(jsonPath("$[0].minFachkraft").value(2))
                .andExpect(jsonPath("$[0].id").isNotEmpty());
    }

    @Test
    void saveReplacesTheOldList() throws Exception {
        save("[%s, %s]".formatted(line(altbau, 1, "FRUEH", 3, 1), line(altbau, 2, "FRUEH", 3, 1)));
        save("[%s]".formatted(line(altbau, 1, "FRUEH", 5, 2)))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].minTotal").value(5));
        save("[]").andExpect(jsonPath("$", hasSize(0)));
        assertThat(db.queryForObject("SELECT count(*) FROM requirement WHERE home_id = ?", Integer.class, homeA)).isZero();
    }

    @Test
    void changeIsAuditedOnlyWhenSomethingChanged() throws Exception {
        save("[%s]".formatted(line(altbau, 1, "FRUEH", 3, 1)));
        save("[%s]".formatted(line(altbau, 1, "FRUEH", 3, 1)));
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND entity = 'requirement'",
                Integer.class, homeA)).isEqualTo(1);
    }

    @Test
    void savedStaffingIsUsedByTheRuleCheck() throws Exception {
        save("[%s]".formatted(line(altbau, 4, "FRUEH", 1, 1)));
        // 2026-12-17 is a Thursday (weekday 4); nobody planned
        mvc.perform(as(PDL_A, "PDL", post("/api/rule-check")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2026-12-17\",\"to\":\"2026-12-17\",\"assignments\":[]}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.violations[*].message", contains(
                        "Do 17.12., Früh Altbau: keine Fachkraft, mindestens 1",
                        "Do 17.12., Früh Altbau: 0 Personen, mindestens 1")));
    }

    @Test
    void otherHomeDoesNotSeeTheList() throws Exception {
        save("[%s]".formatted(line(altbau, 1, "FRUEH", 3, 1)));
        mvc.perform(as(PDL_B, "PDL", get("/api/staffing-requirements"))).andExpect(jsonPath("$", hasSize(0)));
    }

    // ---- invalid ----

    @Test
    void moreFachkraefteThanPeopleIsRejected() throws Exception {
        save("[%s]".formatted(line(altbau, 1, "FRUEH", 1, 2)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("requirements[0].minFachkraft: mehr Fachkräfte (2) als Personen (1)"));
    }

    @Test
    void sameShiftTwiceIsRejected() throws Exception {
        save("[%s, %s]".formatted(line(altbau, 1, "FRUEH", 3, 1), line(altbau, 1, "FRUEH", 4, 1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "requirements[1]: dieser Dienst steht für dieses Haus und diesen Wochentag schon in der Liste"));
        save("[%s, %s]".formatted(line(null, 1, "NACHT", 2, 1), line(null, 1, "NACHT", 3, 1)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void buildingOfAnotherHomeIsRejected() throws Exception {
        save("[%s]".formatted(line(buildingOfB, 1, "FRUEH", 3, 1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("requirements[0].buildingId: Haus nicht gefunden"));
    }

    @Test
    void badFieldsAreNamed() throws Exception {
        save("[%s]".formatted(line(altbau, 8, "FRUEH", -1, 0)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", contains("requirements[0].minTotal", "requirements[0].weekday")));
        save("[%s]".formatted(line(altbau, 1, "VERWALTUNG", 1, 0)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("requirements[0].category"))
                .andExpect(jsonPath("$.detail").value(
                        "requirements[0].category: ungültiger Wert \"VERWALTUNG\". Erlaubt: FRUEH, SPAET, NACHT, GETEILT"));
    }

    @Test
    void wblMayReadButNotChange() throws Exception {
        mvc.perform(as(WBL_A, "WBL", put("/api/staffing-requirements").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requirements\":[]}")))
                .andExpect(status().isForbidden());
    }

    // ---- helpers ----

    private static String line(UUID building, int weekday, String category, int minTotal, int minFachkraft) {
        return "{\"buildingId\":%s,\"weekday\":%d,\"category\":\"%s\",\"minTotal\":%d,\"minFachkraft\":%d}".formatted(
                building == null ? "null" : "\"" + building + "\"", weekday, category, minTotal, minFachkraft);
    }

    private ResultActions save(String lines) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", put("/api/staffing-requirements").contentType(MediaType.APPLICATION_JSON)
                .content("{\"requirements\":" + lines + "}")));
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
