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

/** Staffing API on a real PostgreSQL. Homes, stations and staffing numbers are invented TEST VALUES. */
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
    UUID stationOfB;

    @BeforeEach
    void homes() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Besetzung Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Besetzung Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL'), (?, ?, 'PDL')",
                homeA, PDL_A, homeA, WBL_A, homeB, PDL_B);
        neubau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'NB', 'Neubau') RETURNING id", UUID.class, homeA);
        altbau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau') RETURNING id", UUID.class, homeA);
        stationOfB = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau B') RETURNING id", UUID.class, homeB);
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
                .andExpect(jsonPath("$.validFrom").doesNotExist())
                .andExpect(jsonPath("$.validTo").doesNotExist())
                .andExpect(jsonPath("$.requirements", hasSize(0)));
    }

    @Test
    void pdlSavesTheListAndGetsItBackSorted() throws Exception {
        save("[%s, %s, %s, %s]".formatted(
                line(null, "NACHT", 1, 2, null, null),
                line(neubau, "FRUEH", 1, 2, null, null),
                line(altbau, "SPAET", 1, 2, 1, 3),
                line(altbau, "FRUEH", 1, 2, 2, 3)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requirements", hasSize(4)));

        mvc.perform(as(WBL_A, "WBL", get("/api/staffing-requirements").param("date", "2026-12-01")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.validFrom").value("2026-12-01"))
                .andExpect(jsonPath("$.validTo").doesNotExist())
                // Altbau, Neubau, then all stations; inside Früh, Spät, Nacht, Geteilt
                .andExpect(jsonPath("$.requirements[*].buildingId", contains(altbau.toString(), altbau.toString(), neubau.toString(), null)))
                .andExpect(jsonPath("$.requirements[*].category", contains("FRUEH", "SPAET", "FRUEH", "NACHT")))
                .andExpect(jsonPath("$.requirements[0].minFachkraft").value(1))
                .andExpect(jsonPath("$.requirements[0].minHelfer").value(2))
                .andExpect(jsonPath("$.requirements[0].idealFachkraft").value(2))
                .andExpect(jsonPath("$.requirements[0].idealHelfer").value(3))
                .andExpect(jsonPath("$.requirements[2].idealFachkraft").doesNotExist())
                .andExpect(jsonPath("$.requirements[0].id").isNotEmpty());
    }

    @Test
    void saveReplacesTheOldList() throws Exception {
        save("[%s, %s]".formatted(line(altbau, "FRUEH", 1, 2, null, null), line(altbau, "SPAET", 1, 2, null, null)));
        save("[%s]".formatted(line(altbau, "FRUEH", 2, 3, null, null)))
                .andExpect(jsonPath("$.requirements", hasSize(1)))
                .andExpect(jsonPath("$.requirements[0].minHelfer").value(3));
        save("[]").andExpect(jsonPath("$.requirements", hasSize(0)));
        assertThat(db.queryForObject("SELECT count(*) FROM requirement WHERE home_id = ?", Integer.class, homeA)).isZero();
    }

    @Test
    void changeIsAuditedOnlyWhenSomethingChanged() throws Exception {
        save("[%s]".formatted(line(altbau, "FRUEH", 1, 2, null, null)));
        save("[%s]".formatted(line(altbau, "FRUEH", 1, 2, null, null)));
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND entity = 'requirement'",
                Integer.class, homeA)).isEqualTo(1);
    }

    @Test
    void savedStaffingIsUsedByTheRuleCheckEveryDay() throws Exception {
        save("[%s]".formatted(line(altbau, "FRUEH", 1, 1, null, null)));
        // nobody planned, Thursday and Saturday
        mvc.perform(as(PDL_A, "PDL", post("/api/rule-check").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2026-12-17\",\"to\":\"2026-12-19\",\"assignments\":[]}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hardCount").value(6))
                .andExpect(jsonPath("$.violations[0].message").value("Do 17.12., Früh Altbau: keine Fachkraft, mindestens 1"))
                .andExpect(jsonPath("$.violations[1].message").value("Do 17.12., Früh Altbau: 0 Helfer, mindestens 1"));
    }

    @Test
    void otherHomeDoesNotSeeTheList() throws Exception {
        save("[%s]".formatted(line(altbau, "FRUEH", 1, 2, null, null)));
        mvc.perform(as(PDL_B, "PDL", get("/api/staffing-requirements").param("date", "2026-12-01")))
                .andExpect(jsonPath("$.requirements", hasSize(0)));
    }

    // ---- valid from (user decision 2026-11-27: old plans keep the numbers valid then) ----

    @Test
    void laterListEndsTheOneBefore() throws Exception {
        save("[%s]".formatted(line(altbau, "FRUEH", 1, 2, null, null)));
        saveFrom("2027-01-01", "[%s]".formatted(line(altbau, "FRUEH", 2, 3, null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.validFrom").value("2027-01-01"))
                .andExpect(jsonPath("$.requirements[0].minHelfer").value(3));

        listOn("2026-11-30").andExpect(jsonPath("$.validFrom").doesNotExist()).andExpect(jsonPath("$.requirements", hasSize(0)));
        listOn("2026-12-31")
                .andExpect(jsonPath("$.validFrom").value("2026-12-01"))
                .andExpect(jsonPath("$.validTo").value("2026-12-31"))
                .andExpect(jsonPath("$.requirements[0].minHelfer").value(2));
        listOn("2027-01-01")
                .andExpect(jsonPath("$.validFrom").value("2027-01-01"))
                .andExpect(jsonPath("$.validTo").doesNotExist())
                .andExpect(jsonPath("$.requirements[0].minHelfer").value(3));
    }

    @Test
    void ruleCheckUsesTheListValidOnThePlanStart() throws Exception {
        save("[%s]".formatted(line(altbau, "FRUEH", 0, 2, null, null)));
        saveFrom("2027-01-01", "[%s]".formatted(line(altbau, "FRUEH", 0, 3, null, null)));
        ruleCheck("2026-12-17", "2026-12-17")
                .andExpect(jsonPath("$.violations[0].message").value("Do 17.12., Früh Altbau: 0 Helfer, mindestens 2"));
        ruleCheck("2027-01-07", "2027-01-07")
                .andExpect(jsonPath("$.violations[0].message").value("Do 07.01., Früh Altbau: 0 Helfer, mindestens 3"));
        // before the first list: no staffing known, nothing reported
        ruleCheck("2026-11-19", "2026-11-19").andExpect(jsonPath("$.violations", hasSize(0)));
    }

    @Test
    void emptyListFromADateEndsTheStaffing() throws Exception {
        save("[%s]".formatted(line(altbau, "FRUEH", 1, 2, null, null)));
        saveFrom("2027-01-01", "[]")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.validFrom").value("2027-01-01"))
                .andExpect(jsonPath("$.requirements", hasSize(0)));
        listOn("2026-12-31").andExpect(jsonPath("$.validTo").value("2026-12-31")).andExpect(jsonPath("$.requirements", hasSize(1)));
        listOn("2027-02-01").andExpect(jsonPath("$.validFrom").value("2027-01-01")).andExpect(jsonPath("$.requirements", hasSize(0)));
        // the empty list counts as the latest change
        saveFrom("2026-12-15", "[]").andExpect(status().isConflict());
    }

    @Test
    void sameDateReplacesThatList() throws Exception {
        save("[%s]".formatted(line(altbau, "FRUEH", 1, 2, null, null)));
        saveFrom("2027-01-01", "[%s]".formatted(line(altbau, "FRUEH", 2, 3, null, null)));
        saveFrom("2027-01-01", "[%s]".formatted(line(altbau, "FRUEH", 2, 4, null, null)))
                .andExpect(jsonPath("$.requirements[0].minHelfer").value(4));
        listOn("2026-12-31").andExpect(jsonPath("$.requirements[0].minHelfer").value(2));
        assertThat(db.queryForObject("SELECT count(*) FROM requirement WHERE home_id = ?", Integer.class, homeA)).isEqualTo(2);
    }

    @Test
    void earlierThanTheLatestListIsAConflict() throws Exception {
        saveFrom("2027-01-01", "[%s]".formatted(line(altbau, "FRUEH", 1, 2, null, null)));
        save("[%s]".formatted(line(altbau, "FRUEH", 1, 3, null, null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Es gibt schon eine Besetzung ab 01.01.2027. Gültig ab darf nicht davor liegen."));
    }

    @Test
    void validFromIsNeeded() throws Exception {
        mvc.perform(as(PDL_A, "PDL", put("/api/staffing-requirements").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requirements\":[]}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("validFrom"))
                .andExpect(jsonPath("$.errors[0].message").value("Gültig ab fehlt"));
    }

    // ---- invalid ----

    @Test
    void betterBelowMinimumIsRejected() throws Exception {
        save("[%s]".formatted(line(altbau, "FRUEH", 2, 2, 1, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Zeile 1: Besser Fachkräfte (1) darf nicht unter dem Minimum (2) liegen"))
                .andExpect(jsonPath("$.errors[0].field").value("requirements[0].idealFachkraft"))
                .andExpect(jsonPath("$.errors[0].message").value("Besser Fachkräfte (1) darf nicht unter dem Minimum (2) liegen"));
        save("[%s]".formatted(line(altbau, "FRUEH", 1, 3, null, 2)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Zeile 1: Besser Helfer (2) darf nicht unter dem Minimum (3) liegen"))
                .andExpect(jsonPath("$.errors[0].field").value("requirements[0].idealHelfer"));
    }

    @Test
    void sameShiftTwiceIsRejected() throws Exception {
        save("[%s, %s]".formatted(line(altbau, "FRUEH", 1, 2, null, null), line(altbau, "FRUEH", 1, 3, null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Zeile 2: Dieser Dienst steht für diese Station schon in der Liste"))
                .andExpect(jsonPath("$.errors[0].field").value("requirements[1]"));
        save("[%s, %s]".formatted(line(null, "NACHT", 1, 1, null, null), line(null, "NACHT", 1, 2, null, null)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void stationOfAnotherHomeIsRejected() throws Exception {
        save("[%s]".formatted(line(stationOfB, "FRUEH", 1, 2, null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Zeile 1: Station nicht gefunden"))
                .andExpect(jsonPath("$.errors[0].field").value("requirements[0].buildingId"));
    }

    @Test
    void badFieldsAreNamed() throws Exception {
        save("[%s]".formatted(line(altbau, "FRUEH", -1, 0, null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("requirements[0].minFachkraft"));
        save("[%s]".formatted(line(altbau, "VERWALTUNG", 1, 0, null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("requirements[0].category"))
                .andExpect(jsonPath("$.detail").value(
                        "requirements[0].category: ungültiger Wert \"VERWALTUNG\". Erlaubt: FRUEH, SPAET, NACHT, GETEILT"));
    }

    @Test
    void wblMayReadButNotChange() throws Exception {
        mvc.perform(as(WBL_A, "WBL", put("/api/staffing-requirements").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"validFrom\":\"2026-12-01\",\"requirements\":[]}")))
                .andExpect(status().isForbidden());
    }

    // ---- helpers ----

    private static String line(UUID station, String category, int minFk, int minHelfer, Integer idealFk, Integer idealHelfer) {
        return "{\"buildingId\":%s,\"category\":\"%s\",\"minFachkraft\":%d,\"minHelfer\":%d,\"idealFachkraft\":%s,\"idealHelfer\":%s}"
                .formatted(station == null ? "null" : "\"" + station + "\"", category, minFk, minHelfer, idealFk, idealHelfer);
    }

    /** Saves from 01.12.2026. */
    private ResultActions save(String lines) throws Exception {
        return saveFrom("2026-12-01", lines);
    }

    private ResultActions saveFrom(String validFrom, String lines) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", put("/api/staffing-requirements").contentType(MediaType.APPLICATION_JSON)
                .content("{\"validFrom\":\"" + validFrom + "\",\"requirements\":" + lines + "}")));
    }

    private ResultActions listOn(String date) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", get("/api/staffing-requirements").param("date", date)));
    }

    private ResultActions ruleCheck(String from, String to) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", post("/api/rule-check").contentType(MediaType.APPLICATION_JSON)
                .content("{\"from\":\"%s\",\"to\":\"%s\",\"assignments\":[]}".formatted(from, to))));
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
