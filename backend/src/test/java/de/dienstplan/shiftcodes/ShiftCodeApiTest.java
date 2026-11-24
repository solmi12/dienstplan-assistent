package de.dienstplan.shiftcodes;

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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ShiftCodeApiTest {

    static final UUID USER_A = UUID.fromString("c0000000-0000-4000-8000-0000000000a1");
    static final UUID USER_B = UUID.fromString("c0000000-0000-4000-8000-0000000000b1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    UUID homeA;
    UUID homeB;

    @BeforeEach
    void twoHomesWithTheirOwnLegend() {
        JdbcTemplate jdbc = admin.jdbc();
        homeA = jdbc.queryForObject("INSERT INTO home (name) VALUES ('Codes Haus A') RETURNING id", UUID.class);
        homeB = jdbc.queryForObject("INSERT INTO home (name) VALUES ('Codes Haus B') RETURNING id", UUID.class);
        jdbc.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'PDL')",
                homeA, USER_A, homeB, USER_B);
        String code = """
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, break_min,
                                        hours, counts_for_care, locked, valid_from, valid_to)
                VALUES (?, ?, ?, ?, 'MAIN', ?::time, ?::time, ?, ?, ?, ?, ?::date, ?::date)""";
        // Home A: F6 changed on 1.1.2027 (old version until 31.12.2026), plus SLa and Urlaub.
        jdbc.update(code, homeA, "F6", "Frühdienst", "FRUEH", "06:00", "13:30", 30, 7.00, true, false, "2020-01-01", "2026-12-31");
        jdbc.update(code, homeA, "F6", "Frühdienst", "FRUEH", "06:15", "13:45", 30, 7.00, true, false, "2027-01-01", null);
        jdbc.update(code, homeA, "SLa", "Spätdienst lang", "SPAET", "13:00", "21:30", 30, 8.00, true, false, "2020-01-01", null);
        jdbc.update(code, homeA, "UR", "Urlaub", "ABWESEND", null, null, 0, null, false, true, "2020-01-01", null);
        // Home B: its own code.
        jdbc.update(code, homeB, "FB", "Früh B", "FRUEH", "06:00", "14:00", 30, 7.50, true, false, "2020-01-01", null);
    }

    @AfterEach
    void cleanUp() {
        JdbcTemplate jdbc = admin.jdbc();
        jdbc.update("DELETE FROM shift_code WHERE home_id IN (?, ?)", homeA, homeB);
        jdbc.update("DELETE FROM app_user WHERE home_id IN (?, ?)", homeA, homeB);
        jdbc.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    @Test
    void returnsOnlyTheOwnHomesCodesInLegendOrder() throws Exception {
        mvc.perform(as(USER_A, get("/api/shift-codes").param("date", "2027-03-01")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].code", contains("F6", "SLa", "UR")))
                .andExpect(jsonPath("$[0].start").value("06:15:00"))
                .andExpect(jsonPath("$[0].hours").value(7.0))
                .andExpect(jsonPath("$[2].hours").doesNotExist())
                .andExpect(jsonPath("$[2].locked").value(true));

        mvc.perform(as(USER_B, get("/api/shift-codes").param("date", "2027-03-01")))
                .andExpect(jsonPath("$[*].code", contains("FB")));
    }

    @Test
    void dateSelectsTheVersionValidThatDay() throws Exception {
        mvc.perform(as(USER_A, get("/api/shift-codes").param("date", "2026-12-15")))
                .andExpect(jsonPath("$[0].code").value("F6"))
                .andExpect(jsonPath("$[0].start").value("06:00:00"));
    }

    @Test
    void userWithoutHomeGetsAnEmptyList() throws Exception {
        mvc.perform(as(UUID.randomUUID(), get("/api/shift-codes")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void requiresLogin() throws Exception {
        mvc.perform(get("/api/shift-codes")).andExpect(status().isUnauthorized());
    }

    private static MockHttpServletRequestBuilder as(UUID user, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString())));
    }
}
