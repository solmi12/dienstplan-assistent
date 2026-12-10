package de.dienstplan.rulecheck;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/** Rule settings API on a real PostgreSQL. Homes and the numbers the "PDL" sets are TEST VALUES. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class RuleSettingsApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000003a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000003a2");
    static final UUID PDL_B = UUID.fromString("e0000000-0000-4000-8000-0000000003b1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;

    @BeforeEach
    void homes() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Einstellung Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Einstellung Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL'), (?, ?, 'PDL')",
                homeA, PDL_A, homeA, WBL_A, homeB, PDL_B);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "rule", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    // ---- defaults ----

    @Test
    void withoutSettingsEveryRuleHasItsDefault() throws Exception {
        mvc.perform(as(PDL_A, "PDL", get("/api/rule-settings")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(17)))
                .andExpect(jsonPath("$[*].type", contains("REST_TIME", "MAX_HOURS_PER_DAY", "MIN_FACHKRAFT", "MIN_STAFF", "IDEAL_STAFF",
                        "ALLOWED_GROUP", "ALLOWED_BUILDING", "GROUP_MISSING", "CAN_ONLY", "FIXED_ENTRY", "AZUBI_COUNTS_AS_HELFER",
                        "PREFERENCE_LEARNING", "WEEKENDS", "ACTIVE_DATES", "HOURS_NEAR_SOLL", "LIKES", "HOME_STATION")))
                .andExpect(jsonPath("$[0].label").value("Ruhezeit zwischen zwei Diensten"))
                .andExpect(jsonPath("$[0].kind").value("RULE"))
                .andExpect(jsonPath("$[0].active").value(true))
                .andExpect(jsonPath("$[0].strength").value("HARD"))
                .andExpect(jsonPath("$[0].weight").doesNotExist())
                .andExpect(jsonPath("$[0].hours").value(11))
                .andExpect(jsonPath("$[0].lawHours").value(11))
                .andExpect(jsonPath("$[0].validFrom").doesNotExist())
                .andExpect(jsonPath("$[0].isDefault").value(true))
                .andExpect(jsonPath("$[0].hasHours").value(true))
                .andExpect(jsonPath("$[0].softOnly").value(false))
                .andExpect(jsonPath("$[2].hasHours").value(false))
                .andExpect(jsonPath("$[14].hours").doesNotExist()) // HOURS_NEAR_SOLL: number, but no default
                .andExpect(jsonPath("$[14].hasHours").value(true))
                .andExpect(jsonPath("$[14].softOnly").value(false))
                .andExpect(jsonPath("$[15].softOnly").value(true)) // LIKES
                .andExpect(jsonPath("$[16].softOnly").value(true)) // HOME_STATION
                .andExpect(jsonPath("$[1].hours").value(10))
                .andExpect(jsonPath("$[2].hours").doesNotExist())
                .andExpect(jsonPath("$[4].type").value("IDEAL_STAFF"))
                .andExpect(jsonPath("$[4].strength").value("SOFT"))
                .andExpect(jsonPath("$[4].weight").doesNotExist())
                .andExpect(jsonPath("$[10].kind").value("SWITCH"))
                .andExpect(jsonPath("$[10].active").value(true))
                .andExpect(jsonPath("$[10].strength").doesNotExist())
                .andExpect(jsonPath("$[11].kind").value("LEARNING"))
                .andExpect(jsonPath("$[11].onlyPercent").value(80))
                .andExpect(jsonPath("$[11].likesPercent").value(70))
                .andExpect(jsonPath("$[11].minShifts").doesNotExist())
                .andExpect(jsonPath("$[0].onlyPercent").doesNotExist())
                .andExpect(jsonPath("$[12].label").value("Wochenenden: frei und gearbeitet"))
                .andExpect(jsonPath("$[12].kind").value("RULE"))
                .andExpect(jsonPath("$[12].strength").value("HARD"))
                .andExpect(jsonPath("$[12].minFreeWeekends").value(1))
                .andExpect(jsonPath("$[12].minWorkedWeekends").value(1))
                .andExpect(jsonPath("$[0].minFreeWeekends").doesNotExist())
                .andExpect(jsonPath("$[14].kind").value("RULE"))
                .andExpect(jsonPath("$[14].strength").value("SOFT"))
                .andExpect(jsonPath("$[14].hours").doesNotExist())
                .andExpect(jsonPath("$[15].strength").value("SOFT"))
                .andExpect(jsonPath("$[15].weight").doesNotExist())
                .andExpect(jsonPath("$[16].strength").value("SOFT"));
    }

    @Test
    void pdlSetsTheWeekendNumbers() throws Exception {
        change("WEEKENDS", "{\"active\": true, \"strength\": \"SOFT\", \"weight\": 4, \"minFreeWeekends\": 2, \"minWorkedWeekends\": 0, \"validFrom\": \"2026-12-01\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("WEEKENDS"))
                .andExpect(jsonPath("$.strength").value("SOFT"))
                .andExpect(jsonPath("$.weight").value(4))
                .andExpect(jsonPath("$.minFreeWeekends").value(2))
                .andExpect(jsonPath("$.minWorkedWeekends").value(0))
                .andExpect(jsonPath("$.isDefault").value(false));
        settingsOn("2026-12-01").andExpect(jsonPath("$[12].minFreeWeekends").value(2));
        assertThat(db.queryForObject("SELECT params::text FROM rule WHERE home_id = ? AND type = 'WEEKENDS'", String.class, homeA))
                .isEqualTo("{\"minFreeWeekends\": 2, \"minWorkedWeekends\": 0}");
    }

    @Test
    void weekendNumbersAreChecked() throws Exception {
        change("WEEKENDS", "{\"active\": true, \"strength\": \"HARD\", \"validFrom\": \"2026-12-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", contains("minFreeWeekends", "minWorkedWeekends")));
        change("WEEKENDS", "{\"active\": true, \"strength\": \"HARD\", \"minFreeWeekends\": -1, \"minWorkedWeekends\": 1, \"validFrom\": \"2026-12-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("minFreeWeekends"))
                .andExpect(jsonPath("$.errors[0].message").value("Freie Wochenenden: 0 oder mehr"));
        change("WEEKENDS", "{\"active\": true, \"strength\": \"HARD\", \"minFreeWeekends\": 3, \"minWorkedWeekends\": 2, \"validFrom\": \"2026-12-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", contains("minFreeWeekends", "minWorkedWeekends")))
                .andExpect(jsonPath("$.errors[0].message").value("Frei + gearbeitet zusammen höchstens 4 (jeder Monat hat mindestens 4 Wochenenden)"));
        change("WEEKENDS", "{\"active\": true, \"strength\": \"HARD\", \"minFreeWeekends\": 2, \"minWorkedWeekends\": 2, \"validFrom\": \"2026-12-01\"}")
                .andExpect(status().isOk());
    }

    @Test
    void pdlSetsTheLearningPercentsAndAMinimum() throws Exception {
        change("PREFERENCE_LEARNING", "{\"active\": true, \"onlyPercent\": 95, \"likesPercent\": 75, \"minShifts\": 12, \"validFrom\": \"2026-12-01\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onlyPercent").value(95))
                .andExpect(jsonPath("$.likesPercent").value(75))
                .andExpect(jsonPath("$.minShifts").value(12))
                .andExpect(jsonPath("$.strength").doesNotExist());
        change("PREFERENCE_LEARNING", "{\"active\": true, \"onlyPercent\": 95, \"likesPercent\": 75, \"validFrom\": \"2026-12-01\"}")
                .andExpect(jsonPath("$.minShifts").doesNotExist()); // empty again = no minimum
    }

    @Test
    void learningPercentsAreChecked() throws Exception {
        change("PREFERENCE_LEARNING", "{\"active\": true, \"onlyPercent\": 70, \"likesPercent\": 70, \"validFrom\": \"2026-12-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("„Lieber“ muss unter „Kann nur“ liegen"))
                .andExpect(jsonPath("$.errors[0].field").value("likesPercent"));
        change("PREFERENCE_LEARNING", "{\"active\": true, \"onlyPercent\": 120, \"likesPercent\": 70, \"validFrom\": \"2026-12-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("onlyPercent"));
        change("PREFERENCE_LEARNING", "{\"active\": true, \"onlyPercent\": 90, \"likesPercent\": 70, \"minShifts\": 0, \"validFrom\": \"2026-12-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("minShifts"));
        change("PREFERENCE_LEARNING", "{\"active\": true, \"validFrom\": \"2026-12-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", org.hamcrest.Matchers.contains("onlyPercent", "likesPercent")));
    }

    // ---- changing ----

    @Test
    void pdlChangesANumberFromADate() throws Exception {
        change("REST_TIME", "{\"active\":true,\"strength\":\"HARD\",\"hours\":12,\"validFrom\":\"2027-01-01\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hours").value(12))
                .andExpect(jsonPath("$.lawHours").value(11))
                .andExpect(jsonPath("$.validFrom").value("2027-01-01"))
                .andExpect(jsonPath("$.isDefault").value(false));

        settingsOn("2026-12-31").andExpect(jsonPath("$[0].hours").value(11)).andExpect(jsonPath("$[0].isDefault").value(true));
        settingsOn("2027-01-01").andExpect(jsonPath("$[0].hours").value(12));
    }

    @Test
    void laterChangeEndsTheOneBefore() throws Exception {
        change("REST_TIME", "{\"active\":true,\"strength\":\"HARD\",\"hours\":12,\"validFrom\":\"2027-01-01\"}");
        change("REST_TIME", "{\"active\":true,\"strength\":\"HARD\",\"hours\":13,\"validFrom\":\"2027-03-01\"}")
                .andExpect(status().isOk());

        settingsOn("2027-02-28").andExpect(jsonPath("$[0].hours").value(12));
        settingsOn("2027-03-01").andExpect(jsonPath("$[0].hours").value(13));
        assertThat(db.queryForObject("SELECT valid_to FROM rule WHERE home_id = ? AND valid_from = DATE '2027-01-01'",
                LocalDate.class, homeA)).isEqualTo(LocalDate.parse("2027-02-28"));
    }

    @Test
    void sameDateChangesTheSameSetting() throws Exception {
        change("MAX_HOURS_PER_DAY", "{\"active\":true,\"strength\":\"HARD\",\"hours\":9,\"validFrom\":\"2027-01-01\"}");
        change("MAX_HOURS_PER_DAY", "{\"active\":true,\"strength\":\"HARD\",\"hours\":9.5,\"validFrom\":\"2027-01-01\"}")
                .andExpect(jsonPath("$.hours").value(9.5));
        assertThat(db.queryForObject("SELECT count(*) FROM rule WHERE home_id = ?", Integer.class, homeA)).isEqualTo(1);
    }

    @Test
    void pdlMayTurnTheLawRulesOffAndMakeRulesSoft() throws Exception {
        change("REST_TIME", "{\"active\":false,\"strength\":\"HARD\",\"hours\":11,\"validFrom\":\"2026-01-01\"}")
                .andExpect(jsonPath("$.active").value(false));
        change("CAN_ONLY", "{\"active\":true,\"strength\":\"SOFT\",\"weight\":3,\"validFrom\":\"2026-01-01\"}")
                .andExpect(jsonPath("$.strength").value("SOFT"))
                .andExpect(jsonPath("$.weight").value(3));
        change("HOME_STATION", "{\"active\":true,\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Diese Regel ist immer weich (nur ein Wunsch für den Planvorschlag)"));
    }

    @Test
    void azubiSwitchIsOnlyOnOrOff() throws Exception {
        change("AZUBI_COUNTS_AS_HELFER", "{\"active\":false,\"validFrom\":\"2026-01-01\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.strength").doesNotExist());
    }

    @Test
    void changeIsWrittenToTheAuditLog() throws Exception {
        change("REST_TIME", "{\"active\":true,\"strength\":\"HARD\",\"hours\":12,\"validFrom\":\"2027-01-01\"}");
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND entity = 'rule' AND action = 'UPDATE'",
                Integer.class, homeA)).isEqualTo(1);
    }

    @Test
    void otherHomeKeepsItsDefaults() throws Exception {
        change("REST_TIME", "{\"active\":true,\"strength\":\"HARD\",\"hours\":12,\"validFrom\":\"2026-01-01\"}");
        mvc.perform(as(PDL_B, "PDL", get("/api/rule-settings"))).andExpect(jsonPath("$[0].hours").value(11));
    }

    // ---- invalid ----

    @Test
    void earlierThanTheLatestChangeIsAConflict() throws Exception {
        change("REST_TIME", "{\"active\":true,\"strength\":\"HARD\",\"hours\":12,\"validFrom\":\"2027-03-01\"}");
        change("REST_TIME", "{\"active\":true,\"strength\":\"HARD\",\"hours\":13,\"validFrom\":\"2027-01-01\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Es gibt schon eine Einstellung ab 2027-03-01. Gültig ab darf nicht davor liegen."));
    }

    @Test
    void softRuleNeedsAWeight() throws Exception {
        change("CAN_ONLY", "{\"active\":true,\"strength\":\"SOFT\",\"validFrom\":\"2026-01-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Eine weiche Regel braucht ein Gewicht (1 bis 5)"));
        change("CAN_ONLY", "{\"active\":true,\"strength\":\"SOFT\",\"weight\":7,\"validFrom\":\"2026-01-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("weight"))
                .andExpect(jsonPath("$.errors[0].message").value("Gewicht: 1 bis 5"));
    }

    @Test
    void lieberIsAlwaysSoft() throws Exception {
        change("LIKES", "{\"active\":true,\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("„Lieber“ ist immer weich (hart wäre „Kann nur“)"));
        change("LIKES", "{\"active\":true,\"strength\":\"SOFT\",\"weight\":3,\"validFrom\":\"2026-01-01\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.weight").value(3));
    }

    @Test
    void ruleWithANumberNeedsHours() throws Exception {
        change("REST_TIME", "{\"active\":true,\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Stunden fehlen"));
        change("REST_TIME", "{\"active\":true,\"strength\":\"HARD\",\"hours\":30,\"validFrom\":\"2026-01-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("hours"));
    }

    @Test
    void unknownRuleIsNotFound() throws Exception {
        change("NOT_A_RULE", "{\"active\":true,\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Regel NOT_A_RULE gibt es nicht"));
    }

    // ---- roles ----

    @Test
    void wblMayReadButNotChange() throws Exception {
        mvc.perform(as(WBL_A, "WBL", get("/api/rule-settings"))).andExpect(status().isOk());
        mvc.perform(as(WBL_A, "WBL", put("/api/rule-settings/REST_TIME").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":true,\"strength\":\"HARD\",\"hours\":12,\"validFrom\":\"2026-01-01\"}")))
                .andExpect(status().isForbidden());
    }

    // ---- helpers ----

    private ResultActions change(String type, String body) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", put("/api/rule-settings/" + type)
                .contentType(MediaType.APPLICATION_JSON).content(body)));
    }

    private ResultActions settingsOn(String date) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", get("/api/rule-settings").param("date", date)));
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
