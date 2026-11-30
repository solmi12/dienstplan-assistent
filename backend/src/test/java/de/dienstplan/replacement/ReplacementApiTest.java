package de.dienstplan.replacement;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

/**
 * POST /api/replacements on a real PostgreSQL. Do 17.12.2026 is the absent day. People, staffing numbers,
 * balances and weights are invented TEST VALUES; F6 / S as in the legend.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ReplacementApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000006a1");
    static final UUID MITARBEITER_A = UUID.fromString("e0000000-0000-4000-8000-0000000006a3");
    static final UUID PDL_B = UUID.fromString("e0000000-0000-4000-8000-0000000006b1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;
    UUID altbau;
    UUID fiona;
    UUID fritz;
    UUID hans;
    UUID hilde;
    UUID ina;
    UUID f6;
    UUID s;
    UUID schedule;
    UUID fionaShift;

    @BeforeEach
    void home() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Ersatz Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Ersatz Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'MITARBEITER'), (?, ?, 'PDL')",
                homeA, PDL_A, homeA, MITARBEITER_A, homeB, PDL_B);
        altbau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau') RETURNING id",
                UUID.class, homeA);
        fiona = employee("Fachkraft, Fiona", "FACHKRAFT", true);
        fritz = employee("Fachkraft, Fritz", "FACHKRAFT", true);
        hans = employee("Helfer, Hans", "HELFER", true);
        hilde = employee("Helfer, Hilde", "HELFER", true);
        ina = employee("Inaktiv, Ina", "FACHKRAFT", false);
        f6 = code("F6", "Frühdienst", "FRUEH", "06:15", "13:45", "7.00");
        s = code("S", "Spätdienst", "SPAET", "13:35", "20:45", "6.67");
        db.update("""
                INSERT INTO requirement (home_id, building_id, category, min_fachkraft, min_helfer, valid_from)
                VALUES (?, ?, 'FRUEH', 1, 1, DATE '2000-01-01')""", homeA, altbau);

        schedule = db.queryForObject("INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2026-12-01', 'CHOSEN') RETURNING id",
                UUID.class, homeA);
        fionaShift = assign(fiona, "2026-12-17", f6);
        assign(hans, "2026-12-17", f6);
        assign(hilde, "2026-12-16", s); // 9,5 h rest before F6 on the 17th: excluded

        balance(fritz, "-10");
        balance(hans, "0");
        db.update("INSERT INTO preference (home_id, employee_id, type, value, strength, confirmed) VALUES (?, ?, 'LIKES', 'FRUEH', 'SOFT', true)",
                homeA, fritz);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"assignment", "schedule", "month_balance", "preference", "requirement", "rule",
                "shift_code", "employee_building", "employee", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    @Test
    void candidatesAreRankedWithReasons() throws Exception {
        find(fiona, "2026-12-17")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].date").value("2026-12-17"))
                .andExpect(jsonPath("$.results[0].note").doesNotExist())
                .andExpect(jsonPath("$.results[0].shift.assignmentId").value(fionaShift.toString()))
                .andExpect(jsonPath("$.results[0].shift.code").value("F6"))
                .andExpect(jsonPath("$.results[0].shift.label").value("Frühdienst"))
                .andExpect(jsonPath("$.results[0].shift.category").value("FRUEH"))
                .andExpect(jsonPath("$.results[0].shift.start").value("06:15"))
                .andExpect(jsonPath("$.results[0].shift.end").value("13:45"))
                .andExpect(jsonPath("$.results[0].shift.start2").doesNotExist())
                .andExpect(jsonPath("$.results[0].shift.hours").value(7.0))
                .andExpect(jsonPath("$.results[0].shift.stationCode").value("AB"))
                // only Fritz: Hans works that day, Hilde has too short a rest, Ina is inactive, Fiona is absent
                .andExpect(jsonPath("$.results[0].candidates[*].name", contains("Fachkraft, Fritz")))
                .andExpect(jsonPath("$.results[0].candidates[0].employeeId").value(fritz.toString()))
                .andExpect(jsonPath("$.results[0].candidates[0].group").value("FACHKRAFT"))
                .andExpect(jsonPath("$.results[0].candidates[0].rank").value(1))
                .andExpect(jsonPath("$.results[0].candidates[0].penalty").value(0))
                .andExpect(jsonPath("$.results[0].candidates[0].newSaldo").value(-3.0))
                .andExpect(jsonPath("$.results[0].candidates[0].fillsStaffing").value(true))
                .andExpect(jsonPath("$.results[0].candidates[0].lastResort").value(false))
                .andExpect(jsonPath("$.results[0].candidates[0].reasons[*].kind", contains("OK", "OK", "OK", "OK")))
                .andExpect(jsonPath("$.results[0].candidates[0].reasons[*].text", contains(
                        "Keine Regel verletzt", "Besetzung wieder erfüllt", "Lieber Früh", "Saldo danach: -3,00 h")))
                .andExpect(jsonPath("$.results[0].excluded[*].name", contains("Helfer, Hans", "Helfer, Hilde")))
                .andExpect(jsonPath("$.results[0].excluded[0].reasons[0]").value("Hat am Do 17.12. schon Dienst F6"))
                .andExpect(jsonPath("$.results[0].excluded[1].reasons[0]").value(
                        "Helfer, Hilde: nur 9,5 h Ruhezeit zwischen S (Mi 16.12.) und F6 (Do 17.12.), mindestens 11 h"));
    }

    @Test
    void dayWithoutShiftHasANote() throws Exception {
        find(fiona, "2026-12-18", "2026-12-17")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[*].date", contains("2026-12-17", "2026-12-18")))
                .andExpect(jsonPath("$.results[1].shift").doesNotExist())
                .andExpect(jsonPath("$.results[1].note").value("Kein Dienst eingetragen"))
                .andExpect(jsonPath("$.results[1].candidates", hasSize(0)));
    }

    @Test
    void monthWithoutPlanIsNamed() throws Exception {
        find(fiona, "2026-12-17", "2027-01-05")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Tag 2: Für Januar 2027 gibt es keinen Plan"))
                .andExpect(jsonPath("$.errors[0].field").value("dates[1]"));
    }

    @Test
    void badRequestsAreNamed() throws Exception {
        find(UUID.randomUUID(), "2026-12-17")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("absentEmployeeId"))
                .andExpect(jsonPath("$.errors[0].message").value("Mitarbeiter nicht gefunden"));
        mvc.perform(as(PDL_A, "PDL", body("{\"absentEmployeeId\":\"%s\",\"dates\":[]}".formatted(fiona))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("dates"))
                .andExpect(jsonPath("$.errors[0].message").value("Mindestens ein Tag"));
    }

    @Test
    void otherHomeCannotSeeThePerson() throws Exception {
        mvc.perform(as(PDL_B, "PDL", body("{\"absentEmployeeId\":\"%s\",\"dates\":[\"2026-12-17\"]}".formatted(fiona))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("absentEmployeeId"));
    }

    @Test
    void onlyPdl() throws Exception {
        mvc.perform(as(MITARBEITER_A, "MITARBEITER", body("{\"absentEmployeeId\":\"%s\",\"dates\":[\"2026-12-17\"]}".formatted(fiona))))
                .andExpect(status().isForbidden());
    }

    // ---- helpers ----

    private UUID employee(String name, String group, boolean active) {
        return db.queryForObject("INSERT INTO employee (home_id, name, staff_group, home_building_id, active_until) VALUES (?, ?, ?, ?, ?) RETURNING id",
                UUID.class, homeA, name, group, altbau, active ? null : java.time.LocalDate.parse("2025-12-31"));
    }

    private UUID code(String code, String label, String category, String start, String end, String hours) {
        return db.queryForObject("""
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, hours,
                                        counts_for_care, valid_from)
                VALUES (?, ?, ?, ?, 'MAIN', ?::time, ?::time, ?::numeric, true, DATE '2020-01-01')
                RETURNING id""", UUID.class, homeA, code, label, category, start, end, hours);
    }

    private UUID assign(UUID employee, String date, UUID code) {
        return db.queryForObject("""
                INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, building_id, locked, source)
                VALUES (?, ?, ?, ?::date, ?, ?, false, 'IMPORT') RETURNING id""",
                UUID.class, homeA, schedule, employee, date, code, altbau);
    }

    private void balance(UUID employee, String saldo) {
        db.update("""
                INSERT INTO month_balance (home_id, employee_id, month, soll_hours, ist_hours, saldo)
                VALUES (?, ?, DATE '2026-12-01', 150, 140, ?::numeric)""", homeA, employee, saldo);
    }

    private ResultActions find(UUID absent, String... dates) throws Exception {
        String list = String.join(",", java.util.Arrays.stream(dates).map(d -> "\"" + d + "\"").toList());
        return mvc.perform(as(PDL_A, "PDL", body("{\"absentEmployeeId\":\"%s\",\"dates\":[%s]}".formatted(absent, list))));
    }

    private static MockHttpServletRequestBuilder body(String json) {
        return post("/api/replacements").contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
