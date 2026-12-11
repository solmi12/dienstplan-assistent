package de.dienstplan.rulecheck;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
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

/**
 * Rule-check API on a real PostgreSQL with row-level security. People, homes, staffing numbers and
 * rule settings are invented TEST VALUES; codes F6, S and NFK use times and hours from the real legend.
 * 2026-12-17 is a Thursday.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class RuleCheckApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000002a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000002a2");
    static final UUID MITARBEITER_A = UUID.fromString("e0000000-0000-4000-8000-0000000002a3");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;
    UUID altbau;
    UUID fachkraft;
    UUID helfer;
    UUID ohneGruppe;
    UUID fremd;
    UUID f6;
    UUID s;
    UUID nfk;

    @BeforeEach
    void home() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Regel Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Regel Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL'), (?, ?, 'MITARBEITER')",
                homeA, PDL_A, homeA, WBL_A, homeA, MITARBEITER_A);
        altbau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau') RETURNING id",
                UUID.class, homeA);
        fachkraft = employee(homeA, "Fachkraft, Fiona", "'FACHKRAFT'");
        helfer = employee(homeA, "Helfer, Hans", "'HELFER'");
        ohneGruppe = employee(homeA, "Ohne, Olga", "NULL");
        fremd = employee(homeB, "Fremd, Fritz", "'HELFER'");
        f6 = code("F6", "Frühdienst", "FRUEH", "06:15", "13:45", "7.00", "NULL");
        s = code("S", "Spätdienst", "SPAET", "13:35", "20:45", "6.67", "NULL");
        nfk = code("NFK", "Nacht Fachkraft", "NACHT", "20:45", "06:45", "10.00", "ARRAY['FACHKRAFT']");
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"rule", "requirement", "preference", "shift_code", "employee_building",
                "employee", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    // ---- results ----

    @Test
    void cleanPlanHasNoViolations() throws Exception {
        check("2026-12-17", "2026-12-18", entry(fachkraft, "2026-12-17", f6), entry(fachkraft, "2026-12-18", f6))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hardCount").value(0))
                .andExpect(jsonPath("$.softCount").value(0))
                .andExpect(jsonPath("$.violations", hasSize(0)));
    }

    @Test
    void restTimeIsReportedWithPerson() throws Exception {
        // S ends 20:45, F6 starts 06:15: 9,5 h rest
        check("2026-12-17", "2026-12-18", entry(helfer, "2026-12-17", s), entry(helfer, "2026-12-18", f6))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hardCount").value(1))
                .andExpect(jsonPath("$.violations[0].rule").value("REST_TIME"))
                .andExpect(jsonPath("$.violations[0].strength").value("HARD"))
                .andExpect(jsonPath("$.violations[0].date").value("2026-12-18"))
                .andExpect(jsonPath("$.violations[0].employeeId").value(helfer.toString()))
                .andExpect(jsonPath("$.violations[0].message").value(
                        "Helfer, Hans: nur 9,5 h Ruhezeit zwischen S (Do 17.12.) und F6 (Fr 18.12.), mindestens 11 h"))
                .andExpect(jsonPath("$.violations[0].hint").doesNotExist());
    }

    @Test
    void staffingComesFromTheRequirementTable() throws Exception {
        db.update("INSERT INTO requirement (home_id, building_id, category, min_fachkraft, min_helfer, valid_from) VALUES (?, ?, 'FRUEH', 1, 2, DATE '2000-01-01')",
                homeA, altbau);
        check("2026-12-17", "2026-12-17", entry(helfer, "2026-12-17", f6))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hardCount").value(2))
                .andExpect(jsonPath("$.violations[*].rule", contains("MIN_FACHKRAFT", "MIN_STAFF")))
                .andExpect(jsonPath("$.violations[*].message", contains(
                        "Do 17.12., Früh Altbau: keine Fachkraft, mindestens 1",
                        "Do 17.12., Früh Altbau: 1 Helfer, mindestens 2")))
                .andExpect(jsonPath("$.violations[0].buildingId").value(altbau.toString()));
    }

    @Test
    void counterRowCountsLikeTheStaffingRules() throws Exception {
        db.update("INSERT INTO requirement (home_id, building_id, category, min_fachkraft, min_helfer, ideal_fachkraft, ideal_helfer, valid_from) VALUES (?, ?, 'FRUEH', 1, 1, 1, 2, DATE '2000-01-01')",
                homeA, altbau);
        db.update("INSERT INTO requirement (home_id, building_id, category, min_fachkraft, min_helfer, valid_from) VALUES (?, NULL, 'NACHT', 1, 0, DATE '2000-01-01')",
                homeA);
        String body = "{\"from\":\"2026-12-17\",\"to\":\"2026-12-18\",\"assignments\":[%s]}".formatted(String.join(",",
                entry(fachkraft, "2026-12-17", f6), entry(helfer, "2026-12-17", f6), entry(ohneGruppe, "2026-12-17", f6),
                entry(helfer, "2026-12-18", f6)));
        mvc.perform(as(WBL_A, "WBL", post("/api/rule-check/staffing-count").contentType(MediaType.APPLICATION_JSON).content(body)))
                .andExpect(status().isOk())
                // whole home first, then stations by code
                .andExpect(jsonPath("$.lines[*].shift", contains("NACHT", "FRUEH")))
                .andExpect(jsonPath("$.lines[0].stationCode").doesNotExist())
                .andExpect(jsonPath("$.lines[1].stationCode").value("AB"))
                .andExpect(jsonPath("$.lines[1].idealHelfer").value(2))
                .andExpect(jsonPath("$.days", hasSize(2)))
                // 17th: Früh 1 FK + 1 Helfer (Olga without group counts for nothing) = minimum, not "better"
                .andExpect(jsonPath("$.days[0].counts[1].fachkraft").value(1))
                .andExpect(jsonPath("$.days[0].counts[1].helfer").value(1))
                .andExpect(jsonPath("$.days[0].counts[1].status").value("BELOW_IDEAL"))
                .andExpect(jsonPath("$.days[0].counts[0].status").value("BELOW_MIN"))
                // 18th: no Fachkraft in Früh
                .andExpect(jsonPath("$.days[1].counts[1].status").value("BELOW_MIN"));
        mvc.perform(as(MITARBEITER_A, "MITARBEITER", post("/api/rule-check/staffing-count").contentType(MediaType.APPLICATION_JSON)
                        .content(body)))
                .andExpect(status().isForbidden());
    }

    @Test
    void pdlNumbersFromTheRuleTableAreUsed() throws Exception {
        // F6 ends 13:45, next F6 starts 06:15: 16,5 h rest. Fine with 11 h, too short with 17 h.
        db.update("INSERT INTO rule (home_id, type, params, strength, valid_from) VALUES (?, 'REST_TIME', '{\"hours\": 17}', 'HARD', DATE '2026-01-01')",
                homeA);
        check("2026-12-17", "2026-12-18", entry(helfer, "2026-12-17", f6), entry(helfer, "2026-12-18", f6))
                .andExpect(jsonPath("$.violations[*].rule", contains("REST_TIME")))
                .andExpect(jsonPath("$.violations[0].message", containsString("mindestens 17 h")));
    }

    @Test
    void ruleSettingThatStartsLaterIsNotUsedYet() throws Exception {
        db.update("INSERT INTO rule (home_id, type, params, strength, valid_from) VALUES (?, 'REST_TIME', '{\"hours\": 17}', 'HARD', DATE '2027-01-01')",
                homeA);
        check("2026-12-17", "2026-12-18", entry(helfer, "2026-12-17", f6), entry(helfer, "2026-12-18", f6))
                .andExpect(jsonPath("$.violations", hasSize(0)));
    }

    @Test
    void ruleThePdlTurnedOffIsNotReported() throws Exception {
        db.update("INSERT INTO rule (home_id, type, strength, valid_from, active) VALUES (?, 'REST_TIME', 'HARD', DATE '2026-01-01', false)",
                homeA);
        check("2026-12-17", "2026-12-18", entry(helfer, "2026-12-17", s), entry(helfer, "2026-12-18", f6))
                .andExpect(jsonPath("$.violations", hasSize(0)));
    }

    @Test
    void ruleThePdlMadeSoftIsReportedAsSoft() throws Exception {
        db.update("INSERT INTO rule (home_id, type, params, strength, weight, valid_from) VALUES (?, 'REST_TIME', '{\"hours\": 11}', 'SOFT', 3, DATE '2026-01-01')",
                homeA);
        check("2026-12-17", "2026-12-18", entry(helfer, "2026-12-17", s), entry(helfer, "2026-12-18", f6))
                .andExpect(jsonPath("$.hardCount").value(0))
                .andExpect(jsonPath("$.softCount").value(1))
                .andExpect(jsonPath("$.violations[0].strength").value("SOFT"));
    }

    @Test
    void azubiSwitchFromTheRuleTable() throws Exception {
        UUID azubi = employee(homeA, "Azubi, Ali", "'AZUBI'");
        db.update("INSERT INTO requirement (home_id, building_id, category, min_fachkraft, min_helfer, valid_from) VALUES (?, ?, 'FRUEH', 0, 2, DATE '2000-01-01')",
                homeA, altbau);
        check("2026-12-17", "2026-12-17", entry(helfer, "2026-12-17", f6), entry(azubi, "2026-12-17", f6))
                .andExpect(jsonPath("$.violations", hasSize(0)));
        db.update("INSERT INTO rule (home_id, type, strength, valid_from, active) VALUES (?, 'AZUBI_COUNTS_AS_HELFER', 'HARD', DATE '2026-01-01', false)",
                homeA);
        check("2026-12-17", "2026-12-17", entry(helfer, "2026-12-17", f6), entry(azubi, "2026-12-17", f6))
                .andExpect(jsonPath("$.violations[*].rule", contains("MIN_STAFF")));
    }

    @Test
    void wholeDayEntryAndAShiftOnTheSameDay() throws Exception {
        UUID ur = db.queryForObject("""
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, locked, blocks_day, valid_from)
                VALUES (?, 'UR', 'Urlaub (GW)', 'ABWESEND', 'MAIN', '08:00', '08:00', true, true, DATE '2020-01-01')
                RETURNING id""", UUID.class, homeA);
        check("2026-12-17", "2026-12-17", entry(helfer, "2026-12-17", ur), entry(helfer, "2026-12-17", f6))
                .andExpect(jsonPath("$.violations[*].rule", contains("FIXED_ENTRY")))
                .andExpect(jsonPath("$.violations[0].message").value(
                        "Helfer, Hans: UR am Do 17.12. ist ein ganzer Tag, aber auch F6 eingetragen"));
    }

    @Test
    void otherStationIsAllowedOnlyWhenAdded() throws Exception {
        UUID neubau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'NB', 'Neubau') RETURNING id",
                UUID.class, homeA);
        String inNeubau = "{\"employeeId\":\"%s\",\"date\":\"2026-12-17\",\"shiftCodeId\":\"%s\",\"buildingId\":\"%s\"}"
                .formatted(helfer, f6, neubau);
        check("2026-12-17", "2026-12-17", inNeubau)
                .andExpect(jsonPath("$.violations[*].rule", contains("ALLOWED_BUILDING")))
                .andExpect(jsonPath("$.violations[0].message").value(
                        "Helfer, Hans: F6 im Neubau am Do 17.12., darf nur im Altbau arbeiten"));
        db.update("INSERT INTO employee_building (home_id, employee_id, building_id) VALUES (?, ?, ?)", homeA, helfer, neubau);
        check("2026-12-17", "2026-12-17", inNeubau).andExpect(jsonPath("$.violations", hasSize(0)));
    }

    @Test
    void whoMayWorkItAndMissingGroup() throws Exception {
        check("2026-12-17", "2026-12-17", entry(helfer, "2026-12-17", nfk), entry(ohneGruppe, "2026-12-17", f6))
                .andExpect(jsonPath("$.violations[*].rule", contains("ALLOWED_GROUP", "GROUP_MISSING")))
                .andExpect(jsonPath("$.violations[0].message").value("Helfer, Hans (Helfer): NFK am Do 17.12. ist nur für Fachkraft"))
                .andExpect(jsonPath("$.violations[1].hint").value("Bitte Gruppe festlegen (Fachkraft, Helfer, Azubi, ...)."));
    }

    @Test
    void learnedCanOnlyAsksThePdl() throws Exception {
        db.update("INSERT INTO preference (home_id, employee_id, type, value, strength) VALUES (?, ?, 'ONLY', 'FRUEH', 'HARD')",
                homeA, helfer);
        check("2026-12-17", "2026-12-17", entry(helfer, "2026-12-17", s))
                .andExpect(jsonPath("$.violations[0].rule").value("CAN_ONLY"))
                .andExpect(jsonPath("$.violations[0].message").value("Helfer, Hans arbeitet sonst nur Früh – Spät (S) am Do 17.12.?"))
                .andExpect(jsonPath("$.violations[0].hint").value("Bitte bestätigen: Kann Helfer, Hans auch Spät?"));
    }

    @Test
    void confirmedCanOnlyIsAPlainViolation() throws Exception {
        db.update("INSERT INTO preference (home_id, employee_id, type, value, strength, confirmed) VALUES (?, ?, 'ONLY', 'FRUEH,NACHT', 'HARD', true)",
                homeA, helfer);
        check("2026-12-17", "2026-12-17", entry(helfer, "2026-12-17", s))
                .andExpect(jsonPath("$.violations[0].message").value("Helfer, Hans: Spät (S) am Do 17.12., kann nur Früh und Nacht"))
                .andExpect(jsonPath("$.violations[0].hint").doesNotExist());
    }

    // ---- invalid requests ----

    @Test
    void personOfAnotherHomeIsRejected() throws Exception {
        check("2026-12-17", "2026-12-17", entry(fremd, "2026-12-17", f6))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Eintrag 1: Mitarbeiter nicht gefunden"))
                .andExpect(jsonPath("$.errors[0].field").value("assignments[0].employeeId"))
                .andExpect(jsonPath("$.errors[0].message").value("Mitarbeiter nicht gefunden"));
    }

    @Test
    void entryOutsideThePlanIsRejected() throws Exception {
        check("2026-12-17", "2026-12-17", entry(helfer, "2026-12-20", f6))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Eintrag 1: 20.12.2026 liegt nicht zwischen 17.12.2026 und 17.12.2026"))
                .andExpect(jsonPath("$.errors[0].field").value("assignments[0].date"));
    }

    @Test
    void planEndingBeforeItStartsIsRejected() throws Exception {
        check("2026-12-18", "2026-12-17")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Bis (17.12.2026) liegt vor Von (18.12.2026)"))
                .andExpect(jsonPath("$.errors[0].field").value("to"));
    }

    @Test
    void missingFieldsAreNamed() throws Exception {
        mvc.perform(as(PDL_A, "PDL", post("/api/rule-check").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2026-12-17\",\"to\":\"2026-12-17\",\"assignments\":[{\"employeeId\":\"%s\",\"date\":\"2026-12-17\"}]}"
                                .formatted(helfer))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("assignments[0].shiftCodeId"))
                .andExpect(jsonPath("$.errors[0].message").value("Dienst fehlt"));
    }

    // ---- weekends ----

    @Test
    void weekendRuleUsesTheDefaultsAndThePdlNumbers() throws Exception {
        // whole December, Helfer works only Wed 02.12.: no weekend worked (default: at least 1)
        check("2026-12-01", "2026-12-31", entry(helfer, "2026-12-02", f6))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.violations[*].rule", contains("WEEKENDS")))
                .andExpect(jsonPath("$.violations[0].date").value("2026-12-05"))
                .andExpect(jsonPath("$.violations[0].message").value(
                        "Helfer, Hans: im Dezember 2026 kein Wochenende gearbeitet (4 von 4 frei), mindestens 1"));

        db.update("""
                INSERT INTO rule (home_id, type, params, strength, valid_from)
                VALUES (?, 'WEEKENDS', '{"minFreeWeekends": 1, "minWorkedWeekends": 0}', 'HARD', DATE '2026-01-01')""", homeA);
        check("2026-12-01", "2026-12-31", entry(helfer, "2026-12-02", f6))
                .andExpect(jsonPath("$.violations", hasSize(0)));
    }

    // ---- roles ----

    @Test
    void wblMayCheckButMitarbeiterMayNot() throws Exception {
        mvc.perform(as(WBL_A, "WBL", request("2026-12-17", "2026-12-17"))).andExpect(status().isOk());
        mvc.perform(as(MITARBEITER_A, "MITARBEITER", request("2026-12-17", "2026-12-17"))).andExpect(status().isForbidden());
    }

    // ---- helpers ----

    private UUID employee(UUID home, String name, String group) {
        UUID building = home.equals(homeA) ? altbau : null;
        return db.queryForObject("INSERT INTO employee (home_id, name, staff_group, home_building_id) VALUES (?, ?, "
                + group + ", ?) RETURNING id", UUID.class, home, name, building);
    }

    private UUID code(String code, String label, String category, String start, String end, String hours, String allowed) {
        return db.queryForObject("""
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, hours,
                                        counts_for_care, allowed_qualifications, valid_from)
                VALUES (?, ?, ?, ?, 'MAIN', ?::time, ?::time, ?::numeric, true, %s, DATE '2020-01-01')
                RETURNING id""".formatted(allowed), UUID.class, homeA, code, label, category, start, end, hours);
    }

    /** One entry; care codes go to the Altbau. */
    private String entry(UUID employee, String date, UUID code) {
        return "{\"employeeId\":\"%s\",\"date\":\"%s\",\"shiftCodeId\":\"%s\",\"buildingId\":\"%s\"}"
                .formatted(employee, date, code, altbau);
    }

    private MockHttpServletRequestBuilder request(String from, String to, String... entries) {
        List<String> list = new ArrayList<>(List.of(entries));
        return post("/api/rule-check").contentType(MediaType.APPLICATION_JSON)
                .content("{\"from\":\"%s\",\"to\":\"%s\",\"assignments\":[%s]}".formatted(from, to, String.join(",", list)));
    }

    private ResultActions check(String from, String to, String... entries) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", request(from, to, entries)));
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
