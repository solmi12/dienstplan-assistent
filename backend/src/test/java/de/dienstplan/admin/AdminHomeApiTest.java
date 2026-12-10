package de.dienstplan.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/** First-run setup through /api/admin/homes. Invented home and Keycloak ids. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AdminHomeApiTest {

    static final UUID ADMIN = UUID.fromString("e0000000-0000-4000-8000-00000000ad01");
    static final UUID NEW_PDL = UUID.fromString("e0000000-0000-4000-8000-00000000ad02");
    static final UUID NEW_WBL = UUID.fromString("e0000000-0000-4000-8000-00000000ad03");
    static final String NAME = "Setup-Testhaus Am Park";

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;

    @BeforeEach
    void setUp() {
        db = admin.jdbc();
    }

    @AfterEach
    void cleanUp() {
        List<UUID> homes = db.queryForList("SELECT id FROM home WHERE name = ?", UUID.class, NAME);
        for (UUID home : homes) {
            for (String table : new String[] {"audit_log", "app_user"}) {
                db.update("DELETE FROM " + table + " WHERE home_id = ?", home);
            }
            db.update("DELETE FROM home WHERE id = ?", home);
        }
    }

    @Test
    void adminCreatesAHomeAndItsPdlSeesIt() throws Exception {
        // before: the PDL's login has no home and sees its own id to give to the Admin
        mvc.perform(as(NEW_PDL, "PDL", get("/api/me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(NEW_PDL.toString()))
                .andExpect(jsonPath("$.home").doesNotExist());

        String body = mvc.perform(as(ADMIN, "ADMIN", post("/api/admin/homes").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\" %s \",\"address\":\"\",\"pdlKeycloakId\":\"%s\"}".formatted(NAME, NEW_PDL))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("PDL"))
                .andExpect(jsonPath("$.keycloakId").value(NEW_PDL.toString()))
                .andReturn().getResponse().getContentAsString();
        UUID home = UUID.fromString(JsonPath.read(body, "$.homeId"));

        mvc.perform(as(NEW_PDL, "PDL", get("/api/me")))
                .andExpect(jsonPath("$.home.name").value(NAME));
        assertThat(db.queryForObject("SELECT address FROM home WHERE id = ?", String.class, home)).isNull();
        assertThat(db.queryForList("SELECT entity FROM audit_log WHERE home_id = ? AND user_id IS NULL", String.class, home))
                .containsExactly("home");
        assertThat(db.queryForObject("SELECT after->>'by' FROM audit_log WHERE home_id = ?", String.class, home))
                .isEqualTo(ADMIN.toString());

        // more logins
        mvc.perform(as(ADMIN, "ADMIN", post("/api/admin/homes/" + home + "/users").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keycloakId\":\"%s\",\"role\":\"wbl\"}".formatted(NEW_WBL))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("WBL"));
        mvc.perform(as(NEW_WBL, "WBL", get("/api/me"))).andExpect(jsonPath("$.home.name").value(NAME));

        mvc.perform(as(ADMIN, "ADMIN", get("/api/admin/homes")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.name == '%s')].users".formatted(NAME), hasItem(2)));
    }

    @Test
    void refusals() throws Exception {
        // a login of a home is never the Admin
        mvc.perform(as(NEW_PDL, "PDL", get("/api/admin/homes"))).andExpect(status().isForbidden());

        create("{\"name\":\"\",\"pdlKeycloakId\":\"%s\"}".formatted(NEW_PDL))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].message").value("Name des Hauses fehlt"));
        create("{\"name\":\"%s\",\"pdlKeycloakId\":\"pdl.test\"}".formatted(NAME))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("pdlKeycloakId"));

        String body = create("{\"name\":\"%s\",\"pdlKeycloakId\":\"%s\"}".formatted(NAME, NEW_PDL))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String home = JsonPath.read(body, "$.homeId");

        // the same login cannot get a second home, nor be linked twice
        create("{\"name\":\"%s\",\"pdlKeycloakId\":\"%s\"}".formatted(NAME, NEW_PDL))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Dieser Login gehört schon zu einem Haus"));
        link(home, "{\"keycloakId\":\"%s\",\"role\":\"MITARBEITER\"}".formatted(NEW_PDL)).andExpect(status().isConflict());
        link(home, "{\"keycloakId\":\"%s\",\"role\":\"ADMIN\"}".formatted(NEW_WBL))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("role"));
        link(UUID.randomUUID().toString(), "{\"keycloakId\":\"%s\",\"role\":\"WBL\"}".formatted(NEW_WBL))
                .andExpect(status().isNotFound());
        assertThat(db.queryForObject("SELECT count(*) FROM home WHERE name = ?", Integer.class, NAME)).isEqualTo(1);
    }

    private org.springframework.test.web.servlet.ResultActions create(String json) throws Exception {
        return mvc.perform(as(ADMIN, "ADMIN", post("/api/admin/homes").contentType(MediaType.APPLICATION_JSON).content(json)));
    }

    private org.springframework.test.web.servlet.ResultActions link(String home, String json) throws Exception {
        return mvc.perform(as(ADMIN, "ADMIN", post("/api/admin/homes/" + home + "/users")
                .contentType(MediaType.APPLICATION_JSON).content(json)));
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
