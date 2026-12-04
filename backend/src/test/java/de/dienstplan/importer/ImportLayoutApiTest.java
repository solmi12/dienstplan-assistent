package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/** Managing saved layouts (GET/PUT/DELETE /api/import-layouts) on a real PostgreSQL with row-level security. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ImportLayoutApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000005a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000005a2");
    static final UUID PDL_B = UUID.fromString("e0000000-0000-4000-8000-0000000005b1");
    static final String ONE_ROW = """
            {"dayHeaderRow": 3, "firstDayColumn": "D", "nameColumn": "B", "firstPersonRow": 4, "rowsPerPerson": 1,
             "contract": {"column": "C", "row": 1}}""";

    @Autowired
    org.springframework.test.web.servlet.MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;
    UUID older;
    UUID newer;
    UUID other;

    @BeforeEach
    void twoHomesWithSavedLayouts() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Aufbau Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Aufbau Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL'), (?, ?, 'PDL')",
                homeA, PDL_A, homeA, WBL_A, homeB, PDL_B);
        String insert = """
                INSERT INTO import_layout (home_id, name, layout, last_used_at)
                VALUES (?, ?, ?::jsonb, now() - (? || ' days')::interval) RETURNING id""";
        older = db.queryForObject(insert, UUID.class, homeA, "Aufbau aus alt.xlsx", ONE_ROW, "5");
        // no longer complete (e.g. saved before a rule was added): listed as not valid, never tried on a file
        newer = db.queryForObject(insert, UUID.class, homeA, "Aufbau aus neu.xlsx", "{\"nameColumn\": \"B\"}", "1");
        other = db.queryForObject(insert, UUID.class, homeB, "Aufbau aus B.xlsx", ONE_ROW, "1");
    }

    @AfterEach
    void cleanUp() {
        for (UUID home : new UUID[] {homeA, homeB}) {
            for (String table : new String[] {"audit_log", "import_layout", "app_user"}) {
                db.update("DELETE FROM " + table + " WHERE home_id = ?", home);
            }
            db.update("DELETE FROM home WHERE id = ?", home);
        }
    }

    @Test
    void listsTheHomesLayoutsMostRecentlyUsedFirst() throws Exception {
        mvc.perform(as(PDL_A, "PDL", get("/api/import-layouts")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].name", contains("Aufbau aus neu.xlsx", "Aufbau aus alt.xlsx")))
                .andExpect(jsonPath("$[0].valid").value(false))
                .andExpect(jsonPath("$[1].valid").value(true))
                .andExpect(jsonPath("$[1].layout.nameColumn").value("B"))
                .andExpect(jsonPath("$[1].layout.contract.column").value("C"))
                .andExpect(jsonPath("$[1].lastUsedAt").exists());
    }

    @Test
    void theNameCanBeChangedAndIsAudited() throws Exception {
        mvc.perform(as(PDL_A, "PDL", put("/api/import-layouts/" + older).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"  Handplan Wohnbereich  \"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Handplan Wohnbereich"));
        assertThat(db.queryForObject("SELECT name FROM import_layout WHERE id = ?", String.class, older))
                .isEqualTo("Handplan Wohnbereich");
        assertThat(db.queryForObject("""
                SELECT count(*) FROM audit_log WHERE home_id = ? AND entity = 'import_layout' AND action = 'UPDATE'""",
                Integer.class, homeA)).isEqualTo(1);

        mvc.perform(as(PDL_A, "PDL", put("/api/import-layouts/" + older).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \" \"}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].message").value("Name fehlt"));
    }

    @Test
    void deletingMeansTheNextFileIsAskedAgain() throws Exception {
        mvc.perform(as(PDL_A, "PDL", delete("/api/import-layouts/" + older)))
                .andExpect(status().isNoContent());
        assertThat(db.queryForObject("SELECT count(*) FROM import_layout WHERE home_id = ?", Integer.class, homeA))
                .isEqualTo(1);
        assertThat(db.queryForObject("""
                SELECT count(*) FROM audit_log WHERE home_id = ? AND entity = 'import_layout' AND action = 'DELETE'
                  AND entity_id = ?""", Integer.class, homeA, older)).isEqualTo(1);
        mvc.perform(as(PDL_A, "PDL", delete("/api/import-layouts/" + older)))
                .andExpect(status().isNotFound());
    }

    @Test
    void anotherHomesLayoutIsNotFoundAndOnlyThePdlManages() throws Exception {
        mvc.perform(as(PDL_A, "PDL", delete("/api/import-layouts/" + other)))
                .andExpect(status().isNotFound());
        mvc.perform(as(PDL_A, "PDL", put("/api/import-layouts/" + other).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"fremd\"}")))
                .andExpect(status().isNotFound());
        assertThat(db.queryForObject("SELECT name FROM import_layout WHERE id = ?", String.class, other))
                .isEqualTo("Aufbau aus B.xlsx");

        mvc.perform(as(WBL_A, "WBL", get("/api/import-layouts"))).andExpect(status().isForbidden());
        mvc.perform(as(WBL_A, "WBL", delete("/api/import-layouts/" + older))).andExpect(status().isForbidden());
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString())).authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
