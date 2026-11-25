package de.dienstplan.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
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

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/**
 * Whole chain on a real PostgreSQL, the app connected as the row-level-security user:
 * token -> TenantFilter finds the home -> every connection gets app.home_id -> RLS filters.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class TenantIntegrationTest {

    static final UUID USER_A = UUID.fromString("c0000000-0000-4000-8000-00000000000a");
    static final UUID USER_B = UUID.fromString("c0000000-0000-4000-8000-00000000000b");
    static final UUID USER_WITHOUT_HOME = UUID.fromString("c0000000-0000-4000-8000-0000000000ff");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    /** The application's own JdbcTemplate: app user, tenant-aware connections. */
    @Autowired
    JdbcTemplate appJdbc;

    UUID homeA;
    UUID homeB;

    @BeforeEach
    void twoHomesWithOneUserAndOneEmployeeEach() {
        JdbcTemplate jdbc = admin.jdbc();
        homeA = jdbc.queryForObject("INSERT INTO home (name) VALUES ('Tenant Haus A') RETURNING id", UUID.class);
        homeB = jdbc.queryForObject("INSERT INTO home (name) VALUES ('Tenant Haus B') RETURNING id", UUID.class);
        jdbc.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'PDL')",
                homeA, USER_A, homeB, USER_B);
        jdbc.update("INSERT INTO employee (home_id, name, staff_group) VALUES (?, 'Anders, Anna', 'FACHKRAFT'), (?, 'Berger, Ben', 'FACHKRAFT')",
                homeA, homeB);
    }

    @AfterEach
    void cleanUp() {
        JdbcTemplate jdbc = admin.jdbc();
        jdbc.update("DELETE FROM employee WHERE home_id IN (?, ?)", homeA, homeB);
        jdbc.update("DELETE FROM app_user WHERE home_id IN (?, ?)", homeA, homeB);
        jdbc.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    @Test
    void meShowsTheHomeOfTheLoggedInUser() throws Exception {
        mvc.perform(get("/api/me").with(jwt().jwt(j -> j.subject(USER_A.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.home.id").value(homeA.toString()))
                .andExpect(jsonPath("$.home.name").value("Tenant Haus A"));

        mvc.perform(get("/api/me").with(jwt().jwt(j -> j.subject(USER_B.toString()))))
                .andExpect(jsonPath("$.home.name").value("Tenant Haus B"));
    }

    @Test
    void userWithoutHomeGetsNoHome() throws Exception {
        mvc.perform(get("/api/me").with(jwt().jwt(j -> j.subject(USER_WITHOUT_HOME.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.home").isEmpty());
    }

    @Test
    void homeIsClearedAfterTheRequest() throws Exception {
        mvc.perform(get("/api/me").with(jwt().jwt(j -> j.subject(USER_A.toString()))))
                .andExpect(status().isOk());

        assertThat(TenantContext.currentHome()).isEmpty();
    }

    @Test
    void appConnectionsSeeOnlyTheCurrentHome() {
        assertThat(employeeNames()).as("no home set").isEmpty();

        TenantContext.set(homeA);
        try {
            assertThat(employeeNames()).containsExactly("Anders, Anna");
        } finally {
            TenantContext.clear();
        }

        TenantContext.set(homeB);
        try {
            assertThat(employeeNames()).containsExactly("Berger, Ben");
        } finally {
            TenantContext.clear();
        }

        assertThat(employeeNames()).as("pooled connection reused without home").isEmpty();
    }

    @Test
    void homeLookupFindsOnlyTheHomeId() {
        HomeLookup lookup = new HomeLookup(appJdbc);

        assertThat(lookup.homeOf(USER_A)).contains(homeA);
        assertThat(lookup.homeOf(USER_WITHOUT_HOME)).isEmpty();
    }

    private List<String> employeeNames() {
        return appJdbc.queryForList("SELECT name FROM employee WHERE home_id IN (?, ?) ORDER BY name",
                String.class, homeA, homeB);
    }
}
