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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/**
 * Template rules API on a real PostgreSQL. People, homes and numbers are TEST VALUES; F6 uses the times
 * and hours of the real legend. December 2026: Mon 07.12. – Thu 10.12.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class TemplateRuleApiTest {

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
    UUID altbau;
    UUID nina;
    UUID fremd;
    UUID f6;

    @BeforeEach
    void homes() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Vorlage Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Vorlage Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL'), (?, ?, 'PDL')",
                homeA, PDL_A, homeA, WBL_A, homeB, PDL_B);
        altbau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau') RETURNING id",
                UUID.class, homeA);
        nina = db.queryForObject("INSERT INTO employee (home_id, name, staff_group, home_building_id) VALUES (?, 'Test, Nina', 'FACHKRAFT', ?) RETURNING id",
                UUID.class, homeA, altbau);
        fremd = db.queryForObject("INSERT INTO employee (home_id, name, staff_group) VALUES (?, 'Fremd, Fritz', 'HELFER') RETURNING id",
                UUID.class, homeB);
        f6 = db.queryForObject("""
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, hours, counts_for_care, valid_from)
                VALUES (?, 'F6', 'Frühdienst', 'FRUEH', 'MAIN', '06:15', '13:45', 7.00, true, DATE '2020-01-01') RETURNING id""",
                UUID.class, homeA);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "template_rule", "shift_code", "employee", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    // ---- templates ----

    @Test
    void templatesWithSuggestionsFromTheProjectPlan() throws Exception {
        mvc.perform(as(WBL_A, "WBL", get("/api/rule-templates")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(6)))
                .andExpect(jsonPath("$[0].template").value("MAX_DAYS_IN_ROW"))
                .andExpect(jsonPath("$[0].label").value("Max. Tage am Stück"))
                .andExpect(jsonPath("$[0].param").value("COUNT"))
                .andExpect(jsonPath("$[0].countLabel").value("Tage"))
                .andExpect(jsonPath("$[0].suggestedCount").value(6))
                .andExpect(jsonPath("$[0].suggestedStrength").value("SOFT"))
                .andExpect(jsonPath("$[3].template").value("NEVER_ON_WEEKDAYS"))
                .andExpect(jsonPath("$[3].param").value("WEEKDAYS"))
                .andExpect(jsonPath("$[3].suggestedCount").doesNotExist())
                .andExpect(jsonPath("$[4].param").value("SHIFTS"));
    }

    // ---- adding and using ----

    @Test
    void addedRuleIsUsedByTheRuleCheck() throws Exception {
        create("{\"template\":\"MAX_DAYS_IN_ROW\",\"count\":3,\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.template").value("MAX_DAYS_IN_ROW"))
                .andExpect(jsonPath("$.label").value("Max. Tage am Stück"))
                .andExpect(jsonPath("$.count").value(3))
                .andExpect(jsonPath("$.employeeId").doesNotExist())
                .andExpect(jsonPath("$.weight").doesNotExist());

        mvc.perform(as(PDL_A, "PDL", post("/api/rule-check").contentType(MediaType.APPLICATION_JSON).content("""
                        {"from":"2026-12-07","to":"2026-12-10","assignments":[%s,%s,%s,%s]}"""
                        .formatted(f6("2026-12-07"), f6("2026-12-08"), f6("2026-12-09"), f6("2026-12-10")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.violations[*].rule", contains("MAX_DAYS_IN_ROW")))
                .andExpect(jsonPath("$.violations[0].strength").value("HARD"))
                .andExpect(jsonPath("$.violations[0].message").value(
                        "Test, Nina: 4 Tage am Stück (Mo 07.12. – Do 10.12.), höchstens 3"));
    }

    @Test
    void sameTemplateForEverybodyAndForOnePerson() throws Exception {
        create("{\"template\":\"MAX_DAYS_IN_ROW\",\"count\":6,\"strength\":\"SOFT\",\"weight\":3,\"validFrom\":\"2026-01-01\"}");
        create("{\"template\":\"MAX_DAYS_IN_ROW\",\"employeeId\":\"%s\",\"count\":3,\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}"
                .formatted(nina))
                .andExpect(jsonPath("$.employeeId").value(nina.toString()));
        mvc.perform(as(PDL_A, "PDL", get("/api/template-rules").param("date", "2026-12-01")))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].count", contains(6, 3)));
    }

    @Test
    void weekdaysAndShiftsAreStoredAsSent() throws Exception {
        create("{\"template\":\"NEVER_ON_WEEKDAYS\",\"employeeId\":\"%s\",\"weekdays\":[\"WEDNESDAY\",\"MONDAY\"],\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}"
                .formatted(nina))
                .andExpect(jsonPath("$.weekdays", contains("MONDAY", "WEDNESDAY")))
                .andExpect(jsonPath("$.count").doesNotExist());
        create("{\"template\":\"NOT_NEXT_DAY\",\"after\":\"NACHT\",\"next\":\"FRUEH\",\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}")
                .andExpect(jsonPath("$.after").value("NACHT"))
                .andExpect(jsonPath("$.next").value("FRUEH"))
                .andExpect(jsonPath("$.weekdays", hasSize(0)));
    }

    // ---- changing from a date, ending ----

    @Test
    void changeAppliesFromItsDate() throws Exception {
        String id = idOf(create("{\"template\":\"MAX_DAYS_IN_ROW\",\"count\":6,\"strength\":\"SOFT\",\"weight\":3,\"validFrom\":\"2026-01-01\"}"));
        change(id, "{\"template\":\"MAX_DAYS_IN_ROW\",\"count\":5,\"strength\":\"SOFT\",\"weight\":4,\"validFrom\":\"2027-01-01\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.count").value(5))
                .andExpect(jsonPath("$.validFrom").value("2027-01-01"));

        rulesOn("2026-12-31").andExpect(jsonPath("$[0].count").value(6)).andExpect(jsonPath("$[0].validTo").value("2026-12-31"));
        rulesOn("2027-01-01").andExpect(jsonPath("$[0].count").value(5)).andExpect(jsonPath("$[0].id").value(id));
    }

    @Test
    void sameDateChangesThatVersion() throws Exception {
        String id = idOf(create("{\"template\":\"MAX_NIGHTS_IN_ROW\",\"count\":4,\"strength\":\"SOFT\",\"weight\":3,\"validFrom\":\"2026-01-01\"}"));
        change(id, "{\"template\":\"MAX_NIGHTS_IN_ROW\",\"count\":3,\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}")
                .andExpect(jsonPath("$.count").value(3))
                .andExpect(jsonPath("$.strength").value("HARD"))
                .andExpect(jsonPath("$.weight").doesNotExist());
        assertThat(db.queryForObject("SELECT count(*) FROM template_rule WHERE home_id = ?", Integer.class, homeA)).isEqualTo(1);
    }

    @Test
    void endedRuleNoLongerApplies() throws Exception {
        String id = idOf(create("{\"template\":\"MAX_WEEKENDS_PER_MONTH\",\"count\":2,\"strength\":\"SOFT\",\"weight\":2,\"validFrom\":\"2026-01-01\"}"));
        mvc.perform(as(PDL_A, "PDL", post("/api/template-rules/" + id + "/end").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lastDay\":\"2026-12-31\"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.validTo").value("2026-12-31"));
        rulesOn("2026-12-31").andExpect(jsonPath("$", hasSize(1)));
        rulesOn("2027-01-01").andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void changesAreAudited() throws Exception {
        String id = idOf(create("{\"template\":\"MAX_DAYS_IN_ROW\",\"count\":6,\"strength\":\"SOFT\",\"weight\":3,\"validFrom\":\"2026-01-01\"}"));
        change(id, "{\"template\":\"MAX_DAYS_IN_ROW\",\"count\":5,\"strength\":\"SOFT\",\"weight\":3,\"validFrom\":\"2027-01-01\"}");
        assertThat(db.queryForList("SELECT action FROM audit_log WHERE home_id = ? AND entity = 'template_rule' ORDER BY at",
                String.class, homeA)).containsExactly("CREATE", "UPDATE");
    }

    // ---- invalid ----

    @Test
    void changeBeforeTheNewestVersionIsAConflict() throws Exception {
        String id = idOf(create("{\"template\":\"MAX_DAYS_IN_ROW\",\"count\":6,\"strength\":\"HARD\",\"validFrom\":\"2027-03-01\"}"));
        change(id, "{\"template\":\"MAX_DAYS_IN_ROW\",\"count\":5,\"strength\":\"HARD\",\"validFrom\":\"2027-01-01\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Es gibt schon eine Änderung ab 01.03.2027. Gültig ab darf nicht davor liegen."));
    }

    @Test
    void whatTheTemplateNeedsIsChecked() throws Exception {
        create("{\"template\":\"MAX_DAYS_IN_ROW\",\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Zahl fehlt (Tage)"))
                .andExpect(jsonPath("$.errors[0].field").value("count"));
        create("{\"template\":\"MAX_DAYS_IN_ROW\",\"count\":0,\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}")
                .andExpect(jsonPath("$.detail").value("Zahl: mindestens 1"));
        create("{\"template\":\"NEVER_ON_WEEKDAYS\",\"weekdays\":[],\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}")
                .andExpect(jsonPath("$.errors[0].field").value("weekdays"));
        create("{\"template\":\"NOT_NEXT_DAY\",\"after\":\"NACHT\",\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}")
                .andExpect(jsonPath("$.errors[0].field").value("next"));
        create("{\"template\":\"MAX_DAYS_IN_ROW\",\"count\":6,\"strength\":\"SOFT\",\"validFrom\":\"2026-01-01\"}")
                .andExpect(jsonPath("$.detail").value("Eine weiche Regel braucht ein Gewicht (1 bis 5)"));
        create("{\"template\":\"NOT_NEXT_DAY\",\"after\":\"VERWALTUNG\",\"next\":\"FRUEH\",\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("after"));
    }

    @Test
    void personOfAnotherHomeIsRejected() throws Exception {
        create("{\"template\":\"MAX_DAYS_IN_ROW\",\"employeeId\":\"%s\",\"count\":3,\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}"
                .formatted(fremd))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("employeeId"));
    }

    @Test
    void templateOfARuleCannotChange() throws Exception {
        String id = idOf(create("{\"template\":\"MAX_DAYS_IN_ROW\",\"count\":6,\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}"));
        change(id, "{\"template\":\"MAX_NIGHTS_IN_ROW\",\"count\":4,\"strength\":\"HARD\",\"validFrom\":\"2027-01-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Die Vorlage einer Regel kann nicht geändert werden"));
    }

    // ---- roles and homes ----

    @Test
    void wblMayReadButNotChange() throws Exception {
        mvc.perform(as(WBL_A, "WBL", get("/api/template-rules"))).andExpect(status().isOk());
        mvc.perform(as(WBL_A, "WBL", post("/api/template-rules").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"template\":\"MAX_DAYS_IN_ROW\",\"count\":6,\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}")))
                .andExpect(status().isForbidden());
    }

    @Test
    void otherHomeSeesAndChangesNothing() throws Exception {
        String id = idOf(create("{\"template\":\"MAX_DAYS_IN_ROW\",\"count\":6,\"strength\":\"HARD\",\"validFrom\":\"2026-01-01\"}"));
        mvc.perform(as(PDL_B, "PDL", get("/api/template-rules").param("date", "2026-12-01"))).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(as(PDL_B, "PDL", put("/api/template-rules/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"template\":\"MAX_DAYS_IN_ROW\",\"count\":1,\"strength\":\"HARD\",\"validFrom\":\"2027-01-01\"}")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Regel nicht gefunden"));
    }

    // ---- helpers ----

    private String f6(String date) {
        return "{\"employeeId\":\"%s\",\"date\":\"%s\",\"shiftCodeId\":\"%s\",\"buildingId\":\"%s\"}".formatted(nina, date, f6, altbau);
    }

    private ResultActions create(String body) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", post("/api/template-rules").contentType(MediaType.APPLICATION_JSON).content(body)));
    }

    private ResultActions change(String id, String body) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", put("/api/template-rules/" + id).contentType(MediaType.APPLICATION_JSON).content(body)));
    }

    private ResultActions rulesOn(String date) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", get("/api/template-rules").param("date", date)));
    }

    private static String idOf(ResultActions result) throws Exception {
        MvcResult r = result.andExpect(status().isCreated()).andReturn();
        String body = r.getResponse().getContentAsString();
        int start = body.indexOf("\"id\":\"") + 6;
        return body.substring(start, body.indexOf('"', start));
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
