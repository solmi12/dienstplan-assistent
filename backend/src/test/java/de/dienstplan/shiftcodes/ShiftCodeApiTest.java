package de.dienstplan.shiftcodes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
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

/**
 * Shift-code API on a real PostgreSQL, app connected as the row-level-security user.
 * Code values are copied from docs/shift-codes.csv; people and homes are invented test data.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ShiftCodeApiTest {

    static final UUID PDL_A = UUID.fromString("c0000000-0000-4000-8000-0000000000a1");
    static final UUID WBL_A = UUID.fromString("c0000000-0000-4000-8000-0000000000a2");
    static final UUID MITARBEITER_A = UUID.fromString("c0000000-0000-4000-8000-0000000000a3");
    static final UUID PDL_B = UUID.fromString("c0000000-0000-4000-8000-0000000000b1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;
    UUID pdlUserA;
    UUID f6;
    UUID s;
    UUID ur;
    UUID xOfB;

    @BeforeEach
    void twoHomesWithPartOfTheRealLegend() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Codes Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Codes Haus B') RETURNING id", UUID.class);
        pdlUserA = db.queryForObject("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL') RETURNING id",
                UUID.class, homeA, PDL_A);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'WBL'), (?, ?, 'MITARBEITER'), (?, ?, 'PDL')",
                homeA, WBL_A, homeA, MITARBEITER_A, homeB, PDL_B);
        String code = """
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, break_min,
                                        hours, counts_for_care, locked, valid_from)
                VALUES (?, ?, ?, ?, ?, ?::time, ?::time, ?, ?::numeric, ?, ?, DATE '2000-01-01') RETURNING id""";
        // values as in docs/shift-codes.csv
        f6 = db.queryForObject(code, UUID.class, homeA, "F6", "Frühdienst", "FRUEH", "MAIN", "06:15", "13:45", 30, "7.00", true, false);
        s = db.queryForObject(code, UUID.class, homeA, "S", "Spätdienst", "SPAET", "MAIN", "13:35", "20:45", 30, "6.67", true, false);
        db.queryForObject(code, UUID.class, homeA, "NFK", "Nacht Fachkraft", "NACHT", "MAIN", "20:45", "06:45", 45, "10.00", true, false);
        ur = db.queryForObject(code, UUID.class, homeA, "UR", "Urlaub (GW)", "ABWESEND", "MAIN", "08:00", "08:00", null, null, false, true);
        xOfB = db.queryForObject(code, UUID.class, homeB, "X", "Frei", "MARKER", "MARKER", "12:00", "12:00", null, null, false, false);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "assignment", "schedule", "employee", "shift_code", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    // ---- reading ----

    @Test
    void listShowsOnlyTheOwnHomesCodesWithExactHoursAndSetupWarning() throws Exception {
        mvc.perform(as(PDL_A, "PDL", get("/api/shift-codes")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].code", contains("F6", "S", "NFK", "UR")))
                .andExpect(jsonPath("$[0].hours").value("7.00"))
                .andExpect(jsonPath("$[1].hours").value("6.67"))
                .andExpect(jsonPath("$[2].hours").value("10.00"))
                .andExpect(jsonPath("$[3].hours").doesNotExist())
                .andExpect(jsonPath("$[3].breakMinutes").doesNotExist())
                .andExpect(jsonPath("$[0].needsSetup").value(true))
                .andExpect(jsonPath("$[0].missingSetup", contains("ALLOWED_QUALIFICATIONS", "BUILDING")))
                .andExpect(jsonPath("$[3].needsSetup").value(false))        // UR: absences never need it
                .andExpect(jsonPath("$[3].missingSetup", hasSize(0)))
                .andExpect(jsonPath("$[0].usedInPlans").value(false));

        mvc.perform(as(PDL_B, "PDL", get("/api/shift-codes")))
                .andExpect(jsonPath("$[*].code", contains("X")))
                .andExpect(jsonPath("$[0].needsSetup").value(false));       // X: marks never need it
    }

    @Test
    void categoriesHaveGermanNames() throws Exception {
        mvc.perform(as(MITARBEITER_A, "MITARBEITER", get("/api/shift-codes/categories")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(8)))
                .andExpect(jsonPath("$[0].name").value("FRUEH"))
                .andExpect(jsonPath("$[0].label").value("Früh"))
                .andExpect(jsonPath("$[3].name").value("GETEILT"));
    }

    @Test
    void requiresLogin() throws Exception {
        mvc.perform(get("/api/shift-codes")).andExpect(status().isUnauthorized());
    }

    // ---- who may change ----

    @Test
    void onlyThePdlMayChangeCodes() throws Exception {
        mvc.perform(as(WBL_A, "WBL", post("/api/shift-codes").contentType(MediaType.APPLICATION_JSON).content(s1())))
                .andExpect(status().isForbidden());
        mvc.perform(as(MITARBEITER_A, "MITARBEITER", delete("/api/shift-codes/" + ur)))
                .andExpect(status().isForbidden());
        mvc.perform(as(WBL_A, "WBL", post("/api/shift-codes/" + s + "/retire")))
                .andExpect(status().isForbidden());
        assertThat(count("SELECT count(*) FROM audit_log WHERE home_id = ?", homeA)).isZero();
    }

    // ---- create ----

    @Test
    void pdlCreatesACodeAndTheChangeIsAudited() throws Exception {
        mvc.perform(as(PDL_A, "PDL", post("/api/shift-codes").contentType(MediaType.APPLICATION_JSON).content(s1())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("S1"))
                .andExpect(jsonPath("$.hours").value("5.92"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.needsSetup").value(true));

        Map<String, Object> entry = db.queryForMap("""
                SELECT action, entity, user_id, before, after ->> 'code' AS code, after ->> 'hours' AS hours
                FROM audit_log WHERE home_id = ?""", homeA);
        assertThat(entry).containsEntry("action", "CREATE").containsEntry("entity", "shift_code")
                .containsEntry("user_id", pdlUserA).containsEntry("code", "S1").containsEntry("hours", "5.92");
        assertThat(entry.get("before")).isNull();
    }

    @Test
    void wholeDayDefaultsByCategoryAndThePdlMayChangeIt() throws Exception {
        // left out: yes for ABWESEND / SCHULE, no for working codes
        String urlaub = """
                {"code":"U2","label":"Urlaub Test","category":"ABWESEND","start":"08:00","end":"08:00","validFrom":"2000-01-01"}""";
        mvc.perform(as(PDL_A, "PDL", post("/api/shift-codes").contentType(MediaType.APPLICATION_JSON).content(urlaub)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.blocksDay").value(true));
        mvc.perform(as(PDL_A, "PDL", post("/api/shift-codes").contentType(MediaType.APPLICATION_JSON).content(s1())))
                .andExpect(jsonPath("$.blocksDay").value(false));
        // Wunschfrei: fixed whole-day entry like Urlaub (user decision 2026-11-27); other markers are not
        String wunschfrei = """
                {"code":"WF","label":"Wunsch Frei","category":"MARKER","start":"12:00","end":"12:00","validFrom":"2000-01-01"}""";
        mvc.perform(as(PDL_A, "PDL", post("/api/shift-codes").contentType(MediaType.APPLICATION_JSON).content(wunschfrei)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.locked").value(true))
                .andExpect(jsonPath("$.blocksDay").value(true));
        String frei = """
                {"code":"X2","label":"Frei Test","category":"MARKER","start":"12:00","end":"12:00","validFrom":"2000-01-01"}""";
        mvc.perform(as(PDL_A, "PDL", post("/api/shift-codes").contentType(MediaType.APPLICATION_JSON).content(frei)))
                .andExpect(jsonPath("$.locked").value(false))
                .andExpect(jsonPath("$.blocksDay").value(false));
        // set by the PDL, e.g. an internal training that may go with a shift
        String fortbildung = """
                {"code":"FB2","label":"Fortbildung Test","category":"ABWESEND","start":"12:00","end":"12:00",
                 "blocksDay":false,"validFrom":"2000-01-01"}""";
        mvc.perform(as(PDL_A, "PDL", post("/api/shift-codes").contentType(MediaType.APPLICATION_JSON).content(fortbildung)))
                .andExpect(jsonPath("$.blocksDay").value(false));
    }

    @Test
    void splitShiftCanBeCreated() throws Exception {
        String gd = """
                {"code":"GD","label":"Geteilter Dienst","category":"GETEILT","start":"06:45","end":"10:45",
                 "start2":"15:00","end2":"20:45","hours":"9.75","countsForCare":true,"validFrom":"2000-01-01"}""";
        mvc.perform(as(PDL_A, "PDL", post("/api/shift-codes").contentType(MediaType.APPLICATION_JSON).content(gd)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.start2").value("15:00:00"))
                .andExpect(jsonPath("$.end2").value("20:45:00"))
                .andExpect(jsonPath("$.breakMinutes").doesNotExist());
    }

    @Test
    void sameActiveCodeTwiceIsRefused() throws Exception {
        String f6Again = """
                {"code":"F6","label":"Frühdienst","category":"FRUEH","start":"06:15","end":"13:45",
                 "breakMinutes":30,"hours":"7.00","countsForCare":true,"validFrom":"2000-01-01"}""";
        mvc.perform(as(PDL_A, "PDL", post("/api/shift-codes").contentType(MediaType.APPLICATION_JSON).content(f6Again)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Kürzel F6 gibt es schon"));
    }

    @Test
    void invalidInputIsRefusedWithAReadableMessage() throws Exception {
        String halfSecondRange = """
                {"code":"GD","label":"Geteilter Dienst","category":"GETEILT","start":"06:45","end":"10:45",
                 "start2":"15:00","hours":"9.75","validFrom":"2000-01-01"}""";
        mvc.perform(as(PDL_A, "PDL", post("/api/shift-codes").contentType(MediaType.APPLICATION_JSON).content(halfSecondRange)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Zweiter Zeitraum braucht Beginn und Ende"));

        String emptyQualifications = """
                {"code":"QX","label":"Test","category":"MARKER","allowedQualifications":[],"validFrom":"2000-01-01"}""";
        mvc.perform(as(PDL_A, "PDL", post("/api/shift-codes").contentType(MediaType.APPLICATION_JSON).content(emptyQualifications)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("leer lassen")));

        String hoursWithComma = """
                {"code":"QX","label":"Test","category":"MARKER","hours":"7,00","validFrom":"2000-01-01"}""";
        mvc.perform(as(PDL_A, "PDL", post("/api/shift-codes").contentType(MediaType.APPLICATION_JSON).content(hoursWithComma)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Stunden wie in der Legende, z. B. 7.00"))
                .andExpect(jsonPath("$.errors[0].field").value("hours"));

        String unknownGroup = """
                {"code":"QX","label":"Test","category":"FRUEH","allowedQualifications":["FACHKRAFT","ARZT"],"validFrom":"2000-01-01"}""";
        mvc.perform(as(PDL_A, "PDL", post("/api/shift-codes").contentType(MediaType.APPLICATION_JSON).content(unknownGroup)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Erlaubt: FACHKRAFT, HELFER, AZUBI, VERWALTUNG, SONSTIGE"))
                .andExpect(jsonPath("$.errors[0].field").value("allowedQualifications[1]"));

        String unknownCategory = """
                {"code":"QX","label":"Test","category":"MITTAG","validFrom":"2000-01-01"}""";
        mvc.perform(as(PDL_A, "PDL", post("/api/shift-codes").contentType(MediaType.APPLICATION_JSON).content(unknownCategory)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("category: ungültiger Wert \"MITTAG\". Erlaubt:")));
    }

    // ---- change ----

    @Test
    void settingQualificationsAndBuildingRemovesTheWarning() throws Exception {
        String f6Set = """
                {"code":"F6","label":"Frühdienst","category":"FRUEH","start":"06:15","end":"13:45","breakMinutes":30,
                 "hours":"7.00","countsForCare":true,"allowedQualifications":["FACHKRAFT","HELFER"],
                 "allBuildings":true,"validFrom":"2000-01-01"}""";
        mvc.perform(as(PDL_A, "PDL", put("/api/shift-codes/" + f6).contentType(MediaType.APPLICATION_JSON).content(f6Set)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(f6.toString()))
                .andExpect(jsonPath("$.needsSetup").value(false))
                .andExpect(jsonPath("$.missingSetup", hasSize(0)))
                .andExpect(jsonPath("$.allowedQualifications", contains("FACHKRAFT", "HELFER")));

        assertThat(db.queryForObject("""
                SELECT action || ':' || (before -> 'needsSetup')::text || '>' || (after -> 'needsSetup')::text
                FROM audit_log WHERE home_id = ?""", String.class, homeA)).isEqualTo("UPDATE:true>false");
    }

    @Test
    void codeUsedInAPlanGetsANewVersionInsteadOfBeingChanged() throws Exception {
        usedInAPlan(f6);
        String f6WithQualifications = """
                {"code":"F6","label":"Frühdienst","category":"FRUEH","start":"06:15","end":"13:45","breakMinutes":30,
                 "hours":"7.00","countsForCare":true,"allowedQualifications":["FACHKRAFT","HELFER"],"validFrom":"%s"}""";

        mvc.perform(as(PDL_A, "PDL", put("/api/shift-codes/" + f6).contentType(MediaType.APPLICATION_JSON)
                        .content(f6WithQualifications.formatted("2000-01-01"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("neues \"gültig ab\"")));

        mvc.perform(as(PDL_A, "PDL", put("/api/shift-codes/" + f6).contentType(MediaType.APPLICATION_JSON)
                        .content(f6WithQualifications.formatted("2027-01-01"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(not(f6.toString())))
                .andExpect(jsonPath("$.validFrom").value("2027-01-01"));

        // old plans keep the old version, new dates get the new one
        mvc.perform(as(PDL_A, "PDL", get("/api/shift-codes").param("date", "2026-12-15")))
                .andExpect(jsonPath("$[0].id").value(f6.toString()))
                .andExpect(jsonPath("$[0].validTo").value("2026-12-31"))
                .andExpect(jsonPath("$[0].usedInPlans").value(true));
        mvc.perform(as(PDL_A, "PDL", get("/api/shift-codes").param("date", "2027-01-15")))
                .andExpect(jsonPath("$[0].code").value("F6"))
                .andExpect(jsonPath("$[0].allowedQualifications", contains("FACHKRAFT", "HELFER")));
        assertThat(count("SELECT count(*) FROM audit_log WHERE home_id = ? AND action = 'NEW_VERSION'", homeA)).isEqualTo(1);
    }

    // ---- retire, activate, delete ----

    @Test
    void retiredCodeIsHiddenFromSelectionButKept() throws Exception {
        mvc.perform(as(PDL_A, "PDL", post("/api/shift-codes/" + s + "/retire")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mvc.perform(as(PDL_A, "PDL", get("/api/shift-codes")))
                .andExpect(jsonPath("$[*].code", contains("F6", "NFK", "UR")));
        mvc.perform(as(PDL_A, "PDL", get("/api/shift-codes").param("includeRetired", "true")))
                .andExpect(jsonPath("$[*].code", contains("F6", "S", "NFK", "UR")))
                .andExpect(jsonPath("$[1].active").value(false));

        mvc.perform(as(PDL_A, "PDL", post("/api/shift-codes/" + s + "/activate")))
                .andExpect(jsonPath("$.active").value(true));
        assertThat(db.queryForList("SELECT action FROM audit_log WHERE home_id = ? ORDER BY at", String.class, homeA))
                .containsExactly("RETIRE", "ACTIVATE");
    }

    @Test
    void neverUsedCodeCanBeDeleted() throws Exception {
        mvc.perform(as(PDL_A, "PDL", delete("/api/shift-codes/" + ur))).andExpect(status().isNoContent());

        assertThat(count("SELECT count(*) FROM shift_code WHERE id = ?", ur)).isZero();
        assertThat(db.queryForObject("SELECT action || ':' || (before ->> 'code') FROM audit_log WHERE home_id = ?",
                String.class, homeA)).isEqualTo("DELETE:UR");
    }

    @Test
    void codeUsedInAPlanCanOnlyBeRetired() throws Exception {
        usedInAPlan(f6);

        mvc.perform(as(PDL_A, "PDL", delete("/api/shift-codes/" + f6)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("ausmustern")));
        assertThat(count("SELECT count(*) FROM shift_code WHERE id = ?", f6)).isEqualTo(1);
    }

    @Test
    void anotherHomesCodeIsNotFound() throws Exception {
        mvc.perform(as(PDL_A, "PDL", delete("/api/shift-codes/" + xOfB))).andExpect(status().isNotFound());
        mvc.perform(as(PDL_A, "PDL", post("/api/shift-codes/" + xOfB + "/retire"))).andExpect(status().isNotFound());
        assertThat(count("SELECT count(*) FROM shift_code WHERE id = ? AND active", xOfB)).isEqualTo(1);
    }

    // ---- helpers ----

    /** S1 exactly as in docs/shift-codes.csv. */
    private static String s1() {
        return """
                {"code":"S1","label":"Spätdienst","category":"SPAET","start":"14:20","end":"20:45","breakMinutes":30,
                 "hours":"5.92","countsForCare":true,"validFrom":"2000-01-01"}""";
    }

    private void usedInAPlan(UUID codeId) {
        UUID employee = db.queryForObject(
                "INSERT INTO employee (home_id, name, staff_group) VALUES (?, 'Test, Person', 'HELFER') RETURNING id",
                UUID.class, homeA);
        UUID schedule = db.queryForObject(
                "INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2026-12-01', 'DRAFT') RETURNING id",
                UUID.class, homeA);
        db.update("INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, source) "
                + "VALUES (?, ?, ?, DATE '2026-12-03', ?, 'IMPORT')", homeA, schedule, employee, codeId);
    }

    private long count(String sql, Object... args) {
        return db.queryForObject(sql, Long.class, args);
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
